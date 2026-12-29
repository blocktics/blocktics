package io.blocktics.permissions.access;

import io.blocktics.auth.domain.Permission;
import io.blocktics.auth.domain.Role;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.domain.UserSiteRole;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.repository.UserSiteRoleRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.security.EffectiveAccessQuery;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * {@link EffectiveAccessQuery} con las mismas reglas que {@link AccessServiceImpl}: los roles globales dan sus
 * permisos en toda la instancia; los de sitio, solo los permisos con alcance SITE y solo en su sitio; ADMIN y
 * SUPER_ADMIN tienen acceso total.
 */
@Service
public class EffectiveAccessService implements EffectiveAccessQuery {

    private final UserRepository userRepository;
    private final UserSiteRoleRepository userSiteRoleRepository;
    private final PlatformAPI platformAPI;

    public EffectiveAccessService(UserRepository userRepository,
                                  UserSiteRoleRepository userSiteRoleRepository,
                                  PlatformAPI platformAPI) {
        this.userRepository = userRepository;
        this.userSiteRoleRepository = userSiteRoleRepository;
        this.platformAPI = platformAPI;
    }

    @Override
    @Transactional(readOnly = true)
    public Summary forUser(UUID userId) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        User user = userId == null ? null : userRepository.findByIdAndInstanceId(userId, instanceId).orElse(null);
        if (user == null) return new Summary(null, List.of());

        List<Role> globalRoles = user.getRoles() != null ? user.getRoles() : List.of();
        String full = globalRoles.stream().anyMatch(Role::isSuperAdmin) ? Role.PredefinedRoles.SUPER_ADMIN.name()
            : globalRoles.stream().anyMatch(r -> Role.PredefinedRoles.ADMIN.name().equals(Role.canonicalName(r.getName())))
                ? Role.PredefinedRoles.ADMIN.name() : null;

        Map<String, Builder> byName = new LinkedHashMap<>();
        for (Role role : globalRoles) {
            for (Permission p : permissions(role)) {
                Builder b = byName.computeIfAbsent(p.getName(), k -> new Builder(p));
                b.global = true;
                b.roles.add(role.getName());
            }
        }
        for (UserSiteRole assignment : userSiteRoleRepository.findByUserIdAndInstanceIdWithPermissions(userId, instanceId)) {
            Role role = assignment.getRole();
            if (role == null) continue;
            for (Permission p : permissions(role)) {
                if (!p.isGrantableBySite()) continue;
                Builder b = byName.computeIfAbsent(p.getName(), k -> new Builder(p));
                b.sites.add(assignment.getSiteId());
                b.roles.add(role.getName());
            }
        }
        List<Grant> grants = new ArrayList<>();
        for (Builder b : byName.values()) {
            grants.add(new Grant(b.name, b.label, b.group, b.global,
                b.global ? Set.of() : Set.copyOf(b.sites), List.copyOf(b.roles)));
        }
        grants.sort(Comparator.comparing((Grant g) -> g.group() == null ? "~" : g.group())
            .thenComparing(Grant::label, String.CASE_INSENSITIVE_ORDER));
        return new Summary(full, List.copyOf(grants));
    }

    @Override
    @Transactional(readOnly = true)
    public Profile profile(UUID userId, UUID siteId) {
        User user = userId == null ? null : userRepository.findById(userId).orElse(null);
        if (user == null) return new Profile(null, List.of());
        String first = user.getFirstName() != null ? user.getFirstName().trim() : "";
        String last = user.getLastName() != null ? user.getLastName().trim() : "";
        String name = (first + " " + last).trim();
        Set<String> labels = new LinkedHashSet<>();
        for (Role role : user.getRoles() != null ? user.getRoles() : List.<Role>of()) {
            if (shown(role)) labels.add(label(role));
        }
        if (siteId != null) {
            for (UserSiteRole a : userSiteRoleRepository.findByUserIdAndInstanceIdWithPermissions(userId, user.getInstance() != null ? user.getInstance().getId() : null)) {
                if (siteId.equals(a.getSiteId()) && a.getRole() != null && shown(a.getRole())) labels.add(label(a.getRole()));
            }
        }
        return new Profile(name.isEmpty() ? user.getUsername() : name, List.copyOf(labels));
    }

    /** Roles sin permisos (GUEST, SITE_MEMBER…) no dicen nada del usuario; ADMIN y SUPER_ADMIN sí. */
    private static boolean shown(Role role) {
        String canonical = Role.canonicalName(role.getName());
        return Role.PredefinedRoles.ADMIN.name().equals(canonical) || role.isSuperAdmin()
            || (role.getPermissions() != null && !role.getPermissions().isEmpty());
    }

    private static String label(Role role) {
        String d = role.getDescription();
        if (d != null && !d.isBlank()) {
            int dash = d.indexOf(" — ");
            return (dash > 0 ? d.substring(0, dash) : d).trim();
        }
        String n = role.getName().replace('_', ' ').toLowerCase(java.util.Locale.ROOT);
        return Character.toUpperCase(n.charAt(0)) + n.substring(1);
    }

    private static List<Permission> permissions(Role role) {
        if (role.getPermissions() == null) return List.of();
        return role.getPermissions().stream().filter(p -> !p.isDeprecated()).toList();
    }

    private static final class Builder {
        final String name;
        final String label;
        final String group;
        boolean global;
        final Set<UUID> sites = new LinkedHashSet<>();
        final Set<String> roles = new LinkedHashSet<>();

        Builder(Permission p) {
            this.name = p.getName();
            this.label = p.getDisplayLabel();
            this.group = p.getGroupName() != null ? p.getGroupName() : p.getModule();
        }
    }
}
