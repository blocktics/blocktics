package io.blocktics.registry.web;

import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.TenantContext;
import io.blocktics.platform.app.SlotContribution;
import io.blocktics.registry.AppRegistry;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Inyecta slotMap y currentTenantId en el modelo de cada request del admin panel.
 * slotMap agrupa las SlotContributions por slotId, filtradas por:
 *   - App habilitada para el tenant actual (via PlatformAPI.isAppEnabled)
 *   - Permiso del usuario (si la contribucion requiere uno)
 *
 * Soporta tanto fragmentos HTMX como Client Extensions (Web Components).
 */
@ControllerAdvice
public class SlotContributionAdvice {

    private final AppRegistry appRegistry;
    private final PlatformAPI platformAPI;

    public SlotContributionAdvice(AppRegistry appRegistry, PlatformAPI platformAPI) {
        this.appRegistry = appRegistry;
        this.platformAPI = platformAPI;
    }

    @ModelAttribute("currentTenantId")
    public String currentTenantId(Authentication auth) {
        if (auth == null || !auth.isAuthenticated()) {
            return "";
        }
        try {
            TenantContext tenant = platformAPI.currentTenant();
            return tenant != null && tenant.instanceId() != null ? tenant.instanceId().toString() : "";
        } catch (Exception e) {
            return "";
        }
    }

    @ModelAttribute("slotMap")
    public Map<String, List<SlotContribution>> slotMap(Authentication auth) {
        if (auth == null || !auth.isAuthenticated()) {
            return Map.of();
        }

        // Verificar que hay un tenant activo
        try {
            platformAPI.currentTenant();
        } catch (Exception e) {
            return Map.of();
        }

        // Predicado: app habilitada para el tenant actual
        Predicate<String> enabledFilter = appName -> {
            try {
                return platformAPI.isAppEnabled(appName);
            } catch (Exception e) {
                return false;
            }
        };

        // Recopilar todos los slotIds unicos de todas las apps instaladas
        List<String> allSlotIds = appRegistry.getInstalledApps().stream()
            .flatMap(app -> app.widgets().stream())
            .map(SlotContribution::slotId)
            .distinct()
            .collect(Collectors.toList());

        Map<String, List<SlotContribution>> result = new LinkedHashMap<>();

        for (String slotId : allSlotIds) {
            List<SlotContribution> contributions = appRegistry
                .getWidgetsForSlot(slotId, enabledFilter)
                .stream()
                .filter(w -> w.isPublic() || hasPermission(auth, w.requiredPermission()))
                .collect(Collectors.toList());

            if (!contributions.isEmpty()) {
                result.put(slotId, contributions);
            }
        }

        return result;
    }

    private boolean hasPermission(Authentication auth, String permission) {
        if (permission == null) return true;
        return auth.getAuthorities().stream()
            .anyMatch(a -> a.getAuthority().equals(permission)
                       || a.getAuthority().equals("ROLE_ADMIN")
                       || a.getAuthority().equals("ROLE_SUPER_ADMIN"));
    }
}
