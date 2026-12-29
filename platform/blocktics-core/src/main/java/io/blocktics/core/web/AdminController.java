package io.blocktics.core.web;

import io.blocktics.auth.domain.Instance;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.InstanceRepository;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.security.PanelAccess;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.app.NavContribution;
import io.blocktics.platform.app.PlatformApp;
import io.blocktics.registry.AppRegistry;
import org.springframework.boot.health.actuate.endpoint.CompositeHealthDescriptor;
import org.springframework.boot.health.actuate.endpoint.HealthDescriptor;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.health.contributor.Status;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Controller
@RequestMapping("/admin")
public class AdminController {

    /** Nombres legibles de los servicios que revisa Actuator; los demás se muestran con su nombre técnico. */
    private static final Map<String, String> SERVICE_NAMES = Map.of(
        "db", "Base de datos",
        "redis", "Redis (sesiones y caché)",
        "diskSpace", "Espacio en disco",
        "mail", "Correo",
        "elasticsearch", "Buscador",
        "opensearch", "Buscador");

    /** App en el inicio: su estado en la instancia y la primera pantalla que el usuario puede abrir. */
    public record AppCard(String name, String version, boolean enabled, String href) {}

    private final InstanceRepository instanceRepository;
    private final UserRepository userRepository;
    private final AppRegistry appRegistry;
    private final PlatformAPI platformAPI;
    private final HealthEndpoint healthEndpoint;

    public AdminController(InstanceRepository instanceRepository,
                           UserRepository userRepository,
                           AppRegistry appRegistry,
                           PlatformAPI platformAPI,
                           HealthEndpoint healthEndpoint) {
        this.instanceRepository = instanceRepository;
        this.userRepository = userRepository;
        this.appRegistry = appRegistry;
        this.platformAPI = platformAPI;
        this.healthEndpoint = healthEndpoint;
    }

    @GetMapping({"", "/"})
    public String adminRoot() {
        return "redirect:/admin/dashboard";
    }

    @GetMapping("/dashboard")
    public String dashboard(Authentication authentication, Model model) {
        model.addAttribute("displayName", displayName(authentication));
        model.addAttribute("pageTitle", "Inicio");

        // ADR-0057: quien entra al panel solo por permisos (sin rol de equipo) ve un inicio reducido con sus
        // accesos, sin los contadores de la instancia.
        boolean limited = !hasAnyRole(authentication, PanelAccess.STAFF_ROLES);
        model.addAttribute("limitedPanel", limited);
        if (limited) {
            return "admin/dashboard";
        }

        boolean superAdmin = hasAnyRole(authentication, List.of("ROLE_SUPER_ADMIN"));
        boolean admin = superAdmin || hasAnyRole(authentication, List.of("ROLE_ADMIN"));
        model.addAttribute("showAdminStats", admin);

        // Los totales de toda la plataforma son solo del SUPER_ADMIN: un ADMIN pertenece a una instancia.
        if (superAdmin) {
            model.addAttribute("totalInstances", instanceRepository.count());
            model.addAttribute("activeInstances", instanceRepository.countByStatus(Instance.InstanceStatus.ACTIVE));
            model.addAttribute("totalUsers", userRepository.count());
        }
        if (admin) {
            UUID instanceId = currentInstanceId();
            if (instanceId != null) {
                model.addAttribute("instanceUsers", userRepository.countByInstanceId(instanceId));
            }
        }

        List<AppCard> apps = appRegistry.getInstalledApps().stream()
            .map(this::toCard)
            // Quien no administra apps solo ve las que puede abrir
            .filter(app -> admin || app.href() != null)
            .sorted(Comparator.comparing(AppCard::enabled).reversed()
                .thenComparing(AppCard::name, String.CASE_INSENSITIVE_ORDER))
            .toList();
        model.addAttribute("apps", apps);
        model.addAttribute("enabledApps", apps.stream().filter(AppCard::enabled).count());
        model.addAttribute("cmsEnabled", platformAPI.isAppEnabled("cms"));
        return "admin/dashboard";
    }

    /** Estado real de los servicios. Va aparte porque algunas comprobaciones pueden tardar (correo, buscador). */
    @GetMapping("/dashboard/health")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
    public String health(Model model) {
        HealthDescriptor health = healthEndpoint.health();
        List<String> failing = health instanceof CompositeHealthDescriptor composite
            ? composite.getComponents().entrySet().stream()
                .filter(e -> isDown(e.getValue().getStatus()))
                .map(e -> SERVICE_NAMES.getOrDefault(e.getKey(), e.getKey()))
                .sorted()
                .toList()
            : List.of();
        model.addAttribute("healthy", !isDown(health.getStatus()) && failing.isEmpty());
        model.addAttribute("failing", failing);
        return "admin/fragments/health";
    }

    private AppCard toCard(PlatformApp app) {
        boolean enabled = platformAPI.isAppEnabled(app.descriptor().name());
        String href = !enabled ? null : app.navigation().stream()
            .filter(nav -> nav.isPublic() || platformAPI.hasPermission(nav.permission()))
            .min(Comparator.comparingInt(NavContribution::order))
            .map(NavContribution::routePath)
            .orElse(null);
        return new AppCard(app.descriptor().displayName(), app.descriptor().version(), enabled, href);
    }

    /** Instancia activa (el SUPER_ADMIN puede cambiarla desde la barra); nulo si el usuario no tiene. */
    private UUID currentInstanceId() {
        try {
            return platformAPI.currentTenant().instanceId();
        } catch (IllegalStateException e) {
            return null;
        }
    }

    private static boolean isDown(Status status) {
        return Status.DOWN.equals(status) || Status.OUT_OF_SERVICE.equals(status);
    }

    private static String displayName(Authentication authentication) {
        if (authentication.getPrincipal() instanceof User user
                && user.getFirstName() != null && !user.getFirstName().isBlank()) {
            return user.getFirstName().trim();
        }
        return authentication.getName();
    }

    private static boolean hasAnyRole(Authentication authentication, Collection<String> roles) {
        return authentication.getAuthorities().stream().anyMatch(a -> roles.contains(a.getAuthority()));
    }
}
