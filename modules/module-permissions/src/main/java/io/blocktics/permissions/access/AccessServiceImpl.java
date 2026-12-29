package io.blocktics.permissions.access;

import io.blocktics.auth.domain.Permission;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.security.ApiTokenAuthentication;
import io.blocktics.auth.domain.UserSiteRole;
import io.blocktics.auth.repository.UserSiteRoleRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.SiteContextProvider;
import io.blocktics.platform.api.SiteSummary;
import io.blocktics.platform.event.AccessChangedEvent;
import io.blocktics.platform.security.AccessService;
import io.blocktics.platform.security.PermissionNames;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Implementación de {@link AccessService} (ADR-0057 §5). Bean {@code access} para SpEL:
 * {@code @PreAuthorize("@access.can('cms:pages:write')")}.
 *
 * <ul>
 *   <li>{@code SUPER_ADMIN} puede todo; {@code ADMIN}, todo dentro de su instancia salvo
 *       {@link PermissionNames#SUPER_ADMIN_ONLY} (la autenticación ya está ligada a la instancia).</li>
 *   <li>Los permisos de los roles globales llegan como autoridades de la sesión.</li>
 *   <li>Los roles de sitio se leen de {@code user_site_roles} y se guardan en caché por usuario e
 *       instancia; solo cuentan los permisos con alcance SITE. La caché se vacía con cada
 *       {@link AccessChangedEvent}.</li>
 * </ul>
 */
@Service("access")
public class AccessServiceImpl implements AccessService {

    private static final Logger log = LoggerFactory.getLogger(AccessServiceImpl.class);

    /** Mismo atributo que usa el selector de sitio del panel. */
    static final String SESSION_ACTIVE_SITE_ID = "cms_active_site_id";
    private static final String ROLE_SUPER_ADMIN = "ROLE_SUPER_ADMIN";
    private static final String ROLE_ADMIN = "ROLE_ADMIN";

    private final PlatformAPI platformAPI;
    private final UserSiteRoleRepository userSiteRoleRepository;
    private final ObjectProvider<SiteContextProvider> siteContextProvider;

    /** (usuario, instancia) → sitio → permisos con alcance SITE. */
    private final Map<CacheKey, Map<UUID, Set<String>>> siteGrants = new ConcurrentHashMap<>();

    public AccessServiceImpl(PlatformAPI platformAPI,
                             UserSiteRoleRepository userSiteRoleRepository,
                             ObjectProvider<SiteContextProvider> siteContextProvider) {
        this.platformAPI = platformAPI;
        this.userSiteRoleRepository = userSiteRoleRepository;
        this.siteContextProvider = siteContextProvider;
    }

    @Override
    public boolean can(String permission) {
        return can(permission, activeSiteId());
    }

    @Override
    public boolean can(String permission, UUID siteId) {
        if (permission == null || permission.isBlank()) return false;
        Authentication auth = authentication();
        if (auth == null) return false;
        Set<String> authorities = authorities(auth);
        if (adminGrants(authorities, permission) || authorities.contains(permission)) return true;
        if (siteId == null || SiteSummary.GLOBAL_SCOPE_ID.equals(siteId)) return false;
        Map<UUID, Set<String>> grants = siteGrants(auth);
        return grants.getOrDefault(siteId, Set.of()).contains(permission);
    }

    @Override
    public Set<UUID> sitesWhere(String permission) {
        if (permission == null || permission.isBlank()) return Set.of();
        Authentication auth = authentication();
        if (auth == null) return Set.of();
        Set<String> authorities = authorities(auth);
        if (adminGrants(authorities, permission) || authorities.contains(permission)) {
            return allSites();
        }
        return siteGrants(auth).entrySet().stream()
            .filter(e -> e.getValue().contains(permission))
            .map(Map.Entry::getKey)
            .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void onAccessChanged(AccessChangedEvent event) {
        if (event.userId() == null) {
            siteGrants.clear();
        } else {
            siteGrants.keySet().removeIf(k -> k.userId().equals(event.userId()));
        }
    }

    // ── internos ──────────────────────────────────────────────────────────────

    private static Authentication authentication() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return null;
        }
        return auth;
    }

    private static Set<String> authorities(Authentication auth) {
        Set<String> names = new HashSet<>();
        for (GrantedAuthority a : auth.getAuthorities()) {
            if (a.getAuthority() != null) names.add(a.getAuthority());
        }
        return names;
    }

    /** SUPER_ADMIN puede todo; ADMIN, todo salvo lo reservado a SUPER_ADMIN. */
    private static boolean adminGrants(Set<String> authorities, String permission) {
        if (authorities.contains(ROLE_SUPER_ADMIN)) return true;
        return authorities.contains(ROLE_ADMIN) && !PermissionNames.SUPER_ADMIN_ONLY.contains(permission);
    }

    private Map<UUID, Set<String>> siteGrants(Authentication auth) {
        if (auth instanceof ApiTokenAuthentication) return Map.of();   // RULE-AUTH-010: sin los permisos del dueño
        if (!(auth.getPrincipal() instanceof User user) || user.getId() == null) {
            return Map.of();
        }
        UUID instanceId;
        try {
            instanceId = platformAPI.currentTenant().instanceId();
        } catch (IllegalStateException e) {
            return Map.of();
        }
        return siteGrants.computeIfAbsent(new CacheKey(user.getId(), instanceId), this::loadSiteGrants);
    }

    private Map<UUID, Set<String>> loadSiteGrants(CacheKey key) {
        List<UserSiteRole> assignments =
            userSiteRoleRepository.findByUserIdAndInstanceIdWithPermissions(key.userId(), key.instanceId());
        Map<UUID, Set<String>> bySite = new HashMap<>();
        for (UserSiteRole assignment : assignments) {
            if (assignment.getRole() == null) continue;
            Set<String> perms = bySite.computeIfAbsent(assignment.getSiteId(), k -> new HashSet<>());
            for (Permission p : assignment.getRole().getPermissions()) {
                if (p.isGrantableBySite()) perms.add(p.getName());
            }
        }
        bySite.replaceAll((site, perms) -> Collections.unmodifiableSet(perms));
        return Collections.unmodifiableMap(bySite);
    }

    private Set<UUID> allSites() {
        SiteContextProvider provider = siteContextProvider.getIfAvailable();
        if (provider == null) return Set.of();
        try {
            UUID instanceId = platformAPI.currentTenant().instanceId();
            return provider.findSitesForInstance(instanceId).stream()
                .filter(s -> !s.isGlobal())
                .map(SiteSummary::id)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        } catch (RuntimeException e) {
            log.debug("No se pudieron listar los sitios: {}", e.getMessage());
            return Set.of();
        }
    }

    private static UUID activeSiteId() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs)) {
            return null;
        }
        HttpSession session = attrs.getRequest().getSession(false);
        if (session == null) return null;
        return session.getAttribute(SESSION_ACTIVE_SITE_ID) instanceof UUID id ? id : null;
    }

    private record CacheKey(UUID userId, UUID instanceId) {}
}
