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

import java.util.Comparator;
import java.util.List;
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

        SiteSummary activeSite = resolveActiveScope(request.getSession(false), activeInstanceId, availableSites);
        model.addAttribute("shellActiveSite", activeSite);
        model.addAttribute("isGlobalScope", activeSite != null && activeSite.isGlobal());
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
