package io.blocktics.registry.web;

import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.app.NavContribution;
import io.blocktics.platform.security.AccessService;
import io.blocktics.registry.AppRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Inyecta entradas de navegación en el modelo de cada request admin.
 * Separa contribuciones de Sitio (Product Menu) y de Panel de Control (Instancia).
 */
@ControllerAdvice
public class NavContributionAdvice {

    private final AppRegistry appRegistry;
    private final PlatformAPI platformAPI;

    private AccessService access;

    /** ADR-0057 fase 4: con el módulo de permisos, las entradas se ven según {@link AccessService} (incluye roles de sitio). */
    @Autowired(required = false)
    void setAccess(AccessService access) {
        this.access = access;
    }

    public NavContributionAdvice(AppRegistry appRegistry, PlatformAPI platformAPI) {
        this.appRegistry = appRegistry;
        this.platformAPI = platformAPI;
    }

    @ModelAttribute("navItems")
    public List<NavContribution> navItems(Authentication auth) {
        return resolveAll(auth);
    }

    @ModelAttribute("siteNavItems")
    public List<NavContribution> siteNavItems(Authentication auth) {
        return resolveAll(auth).stream()
            .filter(NavContribution::isSiteScoped)
            .collect(Collectors.toList());
    }

    /** Entradas de sitio agrupadas ({@link NavContribution#group()}), en orden de su primera entrada. */
    @ModelAttribute("siteNavGroups")
    public List<NavGroup> siteNavGroups(Authentication auth) {
        Map<String, List<NavContribution>> byGroup = new LinkedHashMap<>();
        resolveAll(auth).stream()
            .filter(NavContribution::isSiteScoped)
            .filter(NavContribution::isGrouped)
            .forEach(nav -> byGroup.computeIfAbsent(nav.group(), g -> new ArrayList<>()).add(nav));
        return byGroup.entrySet().stream()
            .map(e -> new NavGroup(e.getKey(), List.copyOf(e.getValue())))
            .collect(Collectors.toList());
    }

    @ModelAttribute("controlPanelNavItems")
    public List<NavContribution> controlPanelNavItems(Authentication auth) {
        return resolveAll(auth).stream()
            .filter(NavContribution::isControlPanel)
            .collect(Collectors.toList());
    }

    private List<NavContribution> resolveAll(Authentication auth) {
        if (auth == null || !auth.isAuthenticated()) return List.of();

        return appRegistry.getInstalledApps().stream()
            .filter(app -> {
                try {
                    return platformAPI.isAppEnabled(app.descriptor().name());
                } catch (Exception e) {
                    return false;
                }
            })
            .flatMap(app -> app.navigation().stream())
            .filter(nav -> nav.isPublic() || hasPermission(auth, nav.permission()))
            .sorted(Comparator.comparingInt(NavContribution::order))
            .collect(Collectors.toList());
    }

    private boolean hasPermission(Authentication auth, String permission) {
        if (permission == null) return true;
        if (access != null) {
            try {
                return access.can(permission);
            } catch (RuntimeException e) {
                // sin tenant resuelto: criterio de antes
            }
        }
        return auth.getAuthorities().stream()
            .anyMatch(a -> a.getAuthority().equals(permission)
                       || a.getAuthority().equals("ROLE_ADMIN")
                       || a.getAuthority().equals("ROLE_SUPER_ADMIN"));
    }
}
