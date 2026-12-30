package io.blocktics.core.web;

import io.blocktics.auth.domain.Instance;
import io.blocktics.auth.repository.InstanceRepository;
import io.blocktics.core.platform.PlatformAPIImpl;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.SiteContextProvider;
import io.blocktics.platform.api.SiteSummary;
import io.blocktics.platform.api.TenantContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Inyecta el contexto global estilo Liferay en todas las vistas /admin/**:
 * - Instancia activa y lista de instancias disponibles (solo SUPER_ADMIN)
 * - Ámbito activo: Global (compartido en todos los sitios) o un Sitio concreto
 */
@ControllerAdvice
public class AdminContextAdvice {

    private final PlatformAPI platformAPI;
    private final InstanceRepository instanceRepository;
    private final ObjectProvider<SiteContextProvider> siteContextProvider;

    public AdminContextAdvice(PlatformAPI platformAPI,
                              InstanceRepository instanceRepository,
                              ObjectProvider<SiteContextProvider> siteContextProvider) {
        this.platformAPI = platformAPI;
        this.instanceRepository = instanceRepository;
        this.siteContextProvider = siteContextProvider;
    }

    @ModelAttribute
    public void populateAdminContext(HttpServletRequest request, Authentication auth, Model model) {
        String uri = request.getRequestURI();
        if (uri == null) {
            return;
        }
        boolean isAdminRoute = uri.startsWith("/admin");
        boolean isPageViewRoute = uri.startsWith("/public") || uri.startsWith("/private") || uri.startsWith("/p/") || uri.equals("/p");
        if (!isAdminRoute && !isPageViewRoute) {
            return;
        }
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            if (isPageViewRoute) {
                model.addAttribute("showAdminPanel", false);
            }
            return;
        }

        boolean isSuperAdmin = auth.getAuthorities().stream()
            .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
        boolean isAdminOrSuperAdmin = isSuperAdmin || auth.getAuthorities().stream()
            .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));

        if (isPageViewRoute && !isAdminOrSuperAdmin) {
            model.addAttribute("showAdminPanel", false);
            return;
        }

        TenantContext tenant;
        try {
            tenant = platformAPI.currentTenant();
        } catch (Exception e) {
            if (isPageViewRoute) {
                model.addAttribute("showAdminPanel", false);
            }
            return;
        }

        UUID activeInstanceId = tenant.instanceId();
        Instance activeInstance = instanceRepository.findById(activeInstanceId).orElse(null);
        model.addAttribute("activeInstance", activeInstance);
        model.addAttribute("activeInstanceId", activeInstanceId);
        model.addAttribute("isSuperAdmin", isSuperAdmin);
        model.addAttribute("showAdminPanel", isAdminOrSuperAdmin);

        if (isSuperAdmin) {
            List<Instance> allInstances = instanceRepository.findAll().stream()
                .sorted(Comparator.comparing(Instance::getName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
                .toList();
            model.addAttribute("availableInstances", allInstances);
        } else {
            model.addAttribute("availableInstances", List.of());
        }

        SiteContextProvider provider = siteContextProvider.getIfAvailable();
        List<SiteSummary> availableSites = provider != null
            ? provider.findSitesForInstance(activeInstanceId)
            : List.of();
        model.addAttribute("availableSites", availableSites);
        model.addAttribute("globalScopeId", SiteSummary.GLOBAL_SCOPE_ID);

        HttpSession session = request.getSession(false);
        SiteSummary viewedSite = isPageViewRoute ? siteOfRoute(request, availableSites) : null;
        SiteSummary activeSite = viewedSite != null
            ? viewedSite
            : resolveActiveScope(session, activeInstanceId, availableSites);
        // Ver una página no cambia el sitio de la sesión: otra pestaña del panel podría guardar en el equivocado.
        // El menú lateral lo cambia al pulsar una de sus entradas.
        if (viewedSite != null
                && (session == null || !viewedSite.id().equals(session.getAttribute(PlatformAPIImpl.SESSION_ACTIVE_SITE_ID)))) {
            model.addAttribute("panelSiteSwitch", viewedSite.id());
        }
        model.addAttribute("shellActiveSite", activeSite);
        model.addAttribute("isGlobalScope", activeSite != null && activeSite.isGlobal());
    }

    /** Sitio de la página que se está viendo ({@code /public/{siteCode}/…}), o {@code null} si no es de esta instancia. */
    private static SiteSummary siteOfRoute(HttpServletRequest request, List<SiteSummary> sites) {
        if (!(request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?, ?> variables)
                || !(variables.get("siteCode") instanceof String code)) {
            return null;
        }
        return sites.stream().filter(s -> code.equals(s.code())).findFirst().orElse(null);
    }

    private SiteSummary resolveActiveScope(HttpSession session, UUID instanceId, List<SiteSummary> sites) {
        if (session != null) {
            Object raw = session.getAttribute(PlatformAPIImpl.SESSION_ACTIVE_SITE_ID);
            if (raw instanceof UUID sessionSiteId) {
                if (SiteSummary.GLOBAL_SCOPE_ID.equals(sessionSiteId)) {
                    return SiteSummary.global(instanceId);
                }
                for (SiteSummary s : sites) {
                    if (s.id().equals(sessionSiteId)) {
                        return s;
                    }
                }
            }
        }
        return sites.isEmpty() ? SiteSummary.global(instanceId) : sites.get(0);
    }
}
