package io.blocktics.apps.cms.web;

import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.dto.SiteThemeConfig;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.SiteSummary;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * "Apariencia" del sitio activo (ADR-0056): único lugar donde se edita {@code sites.config.theme}.
 * Vive en "Gestión del Sitio" y opera sobre el sitio elegido en el selector del shell.
 * Guarda a través de {@code POST /admin/cms/sites/{id}/customizer}.
 */
@Controller
@RequestMapping("/admin/cms/appearance")
@PreAuthorize("@access.can('cms:themes:manage')")
public class CmsAppearanceController {

    static final String ACTIVE_SITE_ATTR = "cms_active_site_id";

    private final SiteRepository siteRepository;
    private final PlatformAPI platformAPI;

    public CmsAppearanceController(SiteRepository siteRepository, PlatformAPI platformAPI) {
        this.siteRepository = siteRepository;
        this.platformAPI = platformAPI;
    }

    @GetMapping
    public String appearance(@RequestParam(required = false) UUID siteId,
                             HttpSession session,
                             Model model,
                             RedirectAttributes ra) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        List<Site> sites = siteRepository.findByInstanceId(instanceId).stream()
                .sorted(Comparator.comparing(Site::getName, String.CASE_INSENSITIVE_ORDER))
                .toList();
        if (sites.isEmpty()) {
            ra.addFlashAttribute("errorMessage", "Crea un sitio antes de editar su apariencia.");
            return "redirect:/admin/cms/sites";
        }

        Site site = pick(sites, siteId, session);
        session.setAttribute(ACTIVE_SITE_ATTR, site.getId());

        model.addAttribute("site", site);
        model.addAttribute("siteTheme", SiteThemeConfig.fromSite(site));
        model.addAttribute("themePresets", SiteThemeConfig.allPresets());
        model.addAttribute("appearanceSites", sites);
        model.addAttribute("pageTitle", "Apariencia: " + site.getName());
        return "cms/sites/customizer";
    }

    /** Sitio pedido → sitio activo de la sesión → el primero por nombre. El ámbito Global no tiene tema. */
    private Site pick(List<Site> sites, UUID requested, HttpSession session) {
        UUID wanted = requested;
        if (wanted == null) {
            Object raw = session.getAttribute(ACTIVE_SITE_ATTR);
            if (raw instanceof UUID id && !SiteSummary.GLOBAL_SCOPE_ID.equals(id)) wanted = id;
        }
        if (wanted != null) {
            for (Site s : sites) if (s.getId().equals(wanted)) return s;
        }
        // Igual que el selector del shell (AdminContextAdvice): sin sitio en sesión, el primero por nombre.
        return sites.get(0);
    }
}
