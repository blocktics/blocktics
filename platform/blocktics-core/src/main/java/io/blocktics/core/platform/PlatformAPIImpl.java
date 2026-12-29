package io.blocktics.core.platform;

import io.blocktics.platform.security.AccessService;
import org.springframework.beans.factory.ObjectProvider;

import io.blocktics.auth.domain.Instance;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.InstanceRepository;
import io.blocktics.lifecycle.AppLifecycleManager;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.TenantContext;
import io.blocktics.platform.api.UserContext;
import io.blocktics.platform.event.DomainEvent;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
public class PlatformAPIImpl implements PlatformAPI {

    public static final String SESSION_ACTIVE_INSTANCE_ID = "admin_active_instance_id";
    public static final String SESSION_ACTIVE_SITE_ID = "cms_active_site_id";

    private static final Logger log = LoggerFactory.getLogger(PlatformAPIImpl.class);

    private final ApplicationEventPublisher eventPublisher;
    private final Environment environment;
    private final AppLifecycleManager lifecycleManager;
    private final InstanceRepository instanceRepository;
    private final ObjectProvider<AccessService> accessService;

    public PlatformAPIImpl(ApplicationEventPublisher eventPublisher,
                           Environment environment,
                           AppLifecycleManager lifecycleManager,
                           InstanceRepository instanceRepository,
                           ObjectProvider<AccessService> accessService) {
        this.accessService = accessService;
        this.eventPublisher = eventPublisher;
        this.environment = environment;
        this.lifecycleManager = lifecycleManager;
        this.instanceRepository = instanceRepository;
    }

    @Override
    public UserContext currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getPrincipal() instanceof String) {
            throw new IllegalStateException("No hay usuario autenticado en el contexto actual");
        }

        if (auth.getPrincipal() instanceof User user) {
            Set<String> roles = user.getRoles().stream()
                .map(r -> r.getName())
                .collect(Collectors.toSet());

            UUID instanceId = user.getInstance() != null ? user.getInstance().getId() : null;

            return new UserContext(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                roles,
                instanceId,
                user.getOrganizationId()
            );
        }

        throw new IllegalStateException("El principal autenticado no contiene un tenant validado");
    }

    @Override
    public TenantContext currentTenant() {
        UserContext currentUserContext = currentUser();
        UUID instanceId = currentUserContext.instanceId();
        if (instanceId == null) {
            throw new IllegalStateException("El usuario autenticado no tiene una instancia asignada");
        }

        String instanceDomain = null;
        UUID organizationId = null;

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof User authUser) {
            if (authUser.getInstance() != null) {
                instanceDomain = authUser.getInstance().getDomain();
            }
            organizationId = authUser.getOrganizationId();

            // Cambio de instancia en sesión admin: SOLO para SUPER_ADMIN en requests web (nunca en /api/** stateless)
            Optional<Instance> sessionOverride = resolveSuperAdminSessionInstance(auth);
            if (sessionOverride.isPresent()) {
                Instance target = sessionOverride.get();
                return new TenantContext(target.getId(), target.getDomain(), organizationId);
            }
        }

        return new TenantContext(instanceId, instanceDomain, organizationId);
    }

    /**
     * Resuelve una instancia seleccionada en sesión exclusivamente cuando:
     * 1) El usuario autenticado posee ROLE_SUPER_ADMIN
     * 2) Existe una HttpServletRequest que NO es /api/** (las APIs JWT permanecen estrictamente aisladas)
     * 3) Existe una sesión HTTP activa con admin_active_instance_id válido en BD
     */
    private Optional<Instance> resolveSuperAdminSessionInstance(Authentication auth) {
        boolean isSuperAdmin = auth.getAuthorities().stream()
            .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
        if (!isSuperAdmin) {
            return Optional.empty();
        }

        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs)) {
            return Optional.empty();
        }

        HttpServletRequest request = attrs.getRequest();
        String uri = request.getRequestURI();
        if (uri != null && uri.startsWith("/api/")) {
            return Optional.empty();
        }

        HttpSession session = request.getSession(false);
        if (session == null) {
            return Optional.empty();
        }

        Object attr = session.getAttribute(SESSION_ACTIVE_INSTANCE_ID);
        if (attr instanceof UUID selectedId) {
            return instanceRepository.findById(selectedId);
        }
        return Optional.empty();
    }

    @Override
    public boolean hasPermission(String permission) {
        // ADR-0057: una sola verificación (roles globales, roles de sitio y comodín de ADMIN)
        AccessService access = accessService.getIfAvailable();
        if (access != null) {
            return access.can(permission);
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) return false;

        return auth.getAuthorities().stream()
            .anyMatch(a -> a.getAuthority().equals(permission)
                       || a.getAuthority().equals("ROLE_SUPER_ADMIN")
                       || a.getAuthority().equals("ROLE_ADMIN"));
    }

    @Override
    public void publishEvent(DomainEvent event) {
        log.debug("Publicando evento: {} (tenant={})", event.getClass().getSimpleName(), event.tenantId());
        eventPublisher.publishEvent(event);
    }

    @Override
    public <T> T getConfig(String key, Class<T> type) {
        String value = environment.getProperty("blocktics.config." + key);
        if (value == null) return null;

        if (type == String.class) return type.cast(value);
        if (type == Boolean.class) return type.cast(Boolean.valueOf(value));
        if (type == Integer.class) return type.cast(Integer.valueOf(value));
        if (type == Long.class) return type.cast(Long.valueOf(value));

        log.warn("getConfig: tipo no soportado aún: {}", type.getSimpleName());
        return null;
    }

    @Override
    public boolean isAppEnabled(String appName) {
        if (lifecycleManager == null) return false;
        try {
            UUID instanceId = currentTenant().instanceId();
            return lifecycleManager.isEnabled(appName, instanceId);
        } catch (Exception e) {
            log.debug("isAppEnabled({}): no se pudo resolver tenant — {}", appName, e.getMessage());
            return false;
        }
    }
}
