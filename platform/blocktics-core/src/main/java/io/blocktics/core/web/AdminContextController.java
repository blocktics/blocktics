package io.blocktics.core.web;

import io.blocktics.auth.domain.Instance;
import io.blocktics.auth.repository.InstanceRepository;
import io.blocktics.core.platform.PlatformAPIImpl;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.SiteContextProvider;
import io.blocktics.platform.api.SiteSummary;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Controlador de cambio de contexto en el shell de administración (estilo Liferay):
 * - Cambio de Instancia activa (solo SUPER_ADMIN, en sesión web)
 * - Cambio de Ámbito activo: Global (compartido) o Sitio concreto
 */
@Controller
@RequestMapping("/admin/context")
public class AdminContextController {

    private final InstanceRepository instanceRepository;
    private final PlatformAPI platformAPI;
    private final ObjectProvider<SiteContextProvider> siteContextProvider;

    public AdminContextController(InstanceRepository instanceRepository,
                                  PlatformAPI platformAPI,
                                  ObjectProvider<SiteContextProvider> siteContextProvider) {
        this.instanceRepository = instanceRepository;
        this.platformAPI = platformAPI;
        this.siteContextProvider = siteContextProvider;
    }

    @PostMapping("/instance")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public String switchInstance(@RequestParam UUID instanceId,
                                 @RequestParam(required = false) String returnUrl,
                                 HttpSession session,
                                 RedirectAttributes ra) {
        Optional<Instance> target = instanceRepository.findById(instanceId);
        if (target.isEmpty()) {
            ra.addFlashAttribute("errorMessage", "Instancia no encontrada.");
            return "redirect:/admin/instances";
        }

        session.setAttribute(PlatformAPIImpl.SESSION_ACTIVE_INSTANCE_ID, target.get().getId());
        session.removeAttribute(PlatformAPIImpl.SESSION_ACTIVE_SITE_ID);
        ra.addFlashAttribute("successMessage", "Contexto cambiado a instancia: " + target.get().getName());

        return "redirect:" + sanitizeReturnUrl(returnUrl, "/admin/cms/sites");
    }

    @PostMapping("/site")
    // Cualquiera que haya entrado al panel (ADR-0057 §7); el sitio se valida contra la instancia.
    @PreAuthorize("isAuthenticated()")
    public String switchSite(@RequestParam UUID siteId,
                             @RequestParam(required = false) String returnUrl,
                             HttpSession session,
                             RedirectAttributes ra) {
        // Cambio al Ámbito Global de la instancia
        if (SiteSummary.GLOBAL_SCOPE_ID.equals(siteId)) {
            session.setAttribute(PlatformAPIImpl.SESSION_ACTIVE_SITE_ID, SiteSummary.GLOBAL_SCOPE_ID);
            return "redirect:" + sanitizeReturnUrl(returnUrl, "/admin/cms/content");
        }

        UUID currentInstanceId = platformAPI.currentTenant().instanceId();
        SiteContextProvider provider = siteContextProvider.getIfAvailable();
        if (provider == null) {
            return "redirect:/admin/dashboard";
        }

        List<SiteSummary> sites = provider.findSitesForInstance(currentInstanceId);
        Optional<SiteSummary> match = sites.stream()
            .filter(s -> s.id().equals(siteId))
            .findFirst();

        if (match.isEmpty()) {
            ra.addFlashAttribute("errorMessage", "El sitio seleccionado no pertenece a la instancia actual.");
            return "redirect:/admin/cms/sites";
        }

        session.setAttribute(PlatformAPIImpl.SESSION_ACTIVE_SITE_ID, match.get().id());
        return "redirect:" + sanitizeReturnUrl(returnUrl, "/admin/cms/pages");
    }

    private String sanitizeReturnUrl(String returnUrl, String fallback) {
        if (returnUrl == null || returnUrl.isBlank()) {
            return fallback;
        }
        String trimmed = returnUrl.trim();
        if (trimmed.startsWith("/admin") && !trimmed.startsWith("//") && !trimmed.contains("://")) {
            return trimmed;
        }
        return fallback;
    }
}
