package io.blocktics.apps.cms.web;

import io.blocktics.apps.cms.dashboard.CmsPanelService;
import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.repository.PageRepository;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.SiteContextProvider;
import io.blocktics.platform.api.SiteSummary;
import io.blocktics.platform.security.AccessService;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Endpoints que sirven fragmentos HTML para los widgets del CMS en el dashboard.
 * Cada método retorna un template parcial (sin layout:decorate) cargado lazy por HTMX.
 */
@Controller
@RequestMapping("/admin/cms/widgets")
@PreAuthorize("@access.can('cms:pages:read')")
public class CmsWidgetController {

    private static final String SESSION_ACTIVE_SITE = "cms_active_site_id";
    private static final int RECENT_LIMIT = 6;

    private final PageRepository pageRepository;
    private final SiteRepository siteRepository;
    private final ContentRepository contentRepository;
    private final PlatformAPI platformAPI;
    private final CmsPanelService panelService;
    private final SiteContextProvider siteContextProvider;
    private final AccessService access;

    public CmsWidgetController(PageRepository pageRepository,
                                SiteRepository siteRepository,
                                ContentRepository contentRepository,
                                PlatformAPI platformAPI,
                                CmsPanelService panelService,
                                SiteContextProvider siteContextProvider,
                                AccessService access) {
        this.pageRepository = pageRepository;
        this.siteRepository = siteRepository;
        this.contentRepository = contentRepository;
        this.platformAPI = platformAPI;
        this.panelService = panelService;
        this.siteContextProvider = siteContextProvider;
        this.access = access;
    }

    @GetMapping("/stats")
    public String statsWidget(Model model) {
        UUID instanceId = platformAPI.currentTenant().instanceId();

        long publishedPages = pageRepository.countByInstanceIdAndStatus(instanceId, Page.PageStatus.PUBLISHED);
        long draftPages     = pageRepository.countByInstanceIdAndStatus(instanceId, Page.PageStatus.DRAFT);
        long activeSites    = siteRepository.countByInstanceIdAndStatus(instanceId, Site.SiteStatus.ACTIVE);
        long totalContent   = contentRepository.countByInstanceIdAndArchivedFalse(instanceId);

        model.addAttribute("publishedPages", publishedPages);
        model.addAttribute("draftPages", draftPages);
        model.addAttribute("activeSites", activeSites);
        model.addAttribute("totalContent", totalContent);

        return "cms/widgets/stats";
    }

    /** Visitas de los últimos 30 días en el sitio activo (o en todos los sitios visibles, en Ámbito Global). */
    @GetMapping("/visits")
    public String visitsWidget(HttpSession session, Model model) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        SiteSummary active = activeSite(instanceId, session);
        model.addAttribute("visits", panelService.visits(instanceId, visibleSites("cms:pages:read", active)));
        model.addAttribute("scopeName", active == null ? "Todos los sitios" : active.name());
        return "cms/widgets/visits";
    }

    /** Últimas páginas y contenidos editados, para retomar el trabajo. */
    @GetMapping("/recent")
    public String recentWidget(HttpSession session, Model model) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        SiteSummary active = activeSite(instanceId, session);
        boolean canReadContent = access.can("cms:content:read");
        model.addAttribute("items", panelService.recentEdits(instanceId,
            visibleSites("cms:pages:read", active),
            canReadContent ? visibleSites("cms:content:read", active) : Set.of(),
            canReadContent, RECENT_LIMIT));
        model.addAttribute("showSite", active == null);
        model.addAttribute("hasSites", !siteContextProvider.findSitesForInstance(instanceId).isEmpty());
        return "cms/widgets/recent";
    }

    /** Sitios donde el usuario tiene el permiso, limitados al sitio activo si hay uno. */
    private Set<UUID> visibleSites(String permission, SiteSummary active) {
        Set<UUID> allowed = access.sitesWhere(permission);
        if (active == null) return allowed;
        return allowed.contains(active.id()) ? Set.of(active.id()) : Set.of();
    }

    /** El mismo sitio que muestra la barra del panel; {@code null} en Ámbito Global o si no hay sitios. */
    private SiteSummary activeSite(UUID instanceId, HttpSession session) {
        Object selected = session.getAttribute(SESSION_ACTIVE_SITE);
        if (SiteSummary.GLOBAL_SCOPE_ID.equals(selected)) return null;
        List<SiteSummary> sites = siteContextProvider.findSitesForInstance(instanceId);
        return sites.stream().filter(s -> s.id().equals(selected)).findFirst()
            .orElse(sites.isEmpty() ? null : sites.getFirst());
    }
}
