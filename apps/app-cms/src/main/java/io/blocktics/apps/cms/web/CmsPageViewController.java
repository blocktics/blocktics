package io.blocktics.apps.cms.web;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.cms.domain.CmsDisplayTemplate;
import io.blocktics.apps.cms.domain.Content;
import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.dto.PageLayoutDto;
import io.blocktics.apps.cms.dto.SiteThemeConfig;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.repository.PageRepository;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.apps.cms.service.CmsDisplayTemplateService;
import io.blocktics.apps.cms.service.ContentRenderService;
import io.blocktics.apps.cms.widget.NavigationTreeService;
import io.blocktics.apps.cms.widget.PageWidgetCatalog;
import io.blocktics.apps.cms.widget.PageWidgetRenderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;

import java.util.*;

/**
 * Renderer de páginas CMS con separación explícita estilo Liferay:
 * - /public/{siteCode} y /public/{siteCode}/{slug}   → Páginas Públicas (acceso abierto)
 * - /private/{siteCode} y /private/{siteCode}/{slug} → Páginas Privadas (requiere autenticación)
 * - /p/{siteCode} y /p/{siteCode}/{slug}             → Alias retrocompatible
 */
@Controller
public class CmsPageViewController {

    private static final Logger log = LoggerFactory.getLogger(CmsPageViewController.class);

    private static final String VIEW_PAGE      = "cms/page-view";
    private static final String VIEW_NOT_FOUND = "cms/page-not-found";

    private enum RouteVisibility {
        PUBLIC_ONLY,
        PRIVATE_ONLY,
        LEGACY_ANY
    }

    public record RenderedWidgetBlock(
            String widgetCode,
            String title,
            String displayTemplateId,
            String configJson,
            String html
    ) {}

    public record RenderedSectionBlock(
            String type,
            Content content,
            RenderedWidgetBlock widget
    ) {
        /** Contenido fuera de sus fechas: quien edita lo conserva, pero solo lo ve en modo edición. */
        public boolean outOfWindow() {
            return content != null && !content.visibilityWindow().visibleToday();
        }

        public boolean hasWidget() {
            return "widget".equals(type) && widget != null;
        }

        public boolean hasContent() {
            return "content".equals(type) && content != null;
        }
    }

    public record RenderedSlot(
            int index,
            String colSpanClass,
            List<RenderedSectionBlock> blocks,
            List<RenderedRow> rows
    ) {
        public boolean isEmpty() {
            return blocks.isEmpty() && rows.stream().flatMap(r -> r.slots().stream()).allMatch(RenderedSlot::isEmpty);
        }
    }

    /** Fila dentro de una columna; sus columnas ya no se dividen en más filas. */
    public record RenderedRow(PageLayoutDto.LayoutRowDto config, List<RenderedSlot> slots) {}

    public record RenderedSection(
            PageLayoutDto.LayoutSectionDto config,
            String backgroundJson,
            List<RenderedSlot> slots
    ) {
        public boolean isEmpty() {
            return slots == null || slots.stream().allMatch(RenderedSlot::isEmpty);
        }

        /** La sección, o todo lo que contiene, está fuera de sus fechas. */
        public boolean outOfWindow() {
            return !config.visibilityWindow().visibleToday()
                || (!isEmpty() && slots.stream().flatMap(s -> s.blocks().stream()).allMatch(RenderedSectionBlock::outOfWindow));
        }
    }

    private final SiteRepository siteRepository;
    private final PageRepository pageRepository;
    private final ContentRepository contentRepository;
    private final PageWidgetRenderService widgetRenderService;
    private final PageWidgetCatalog widgetCatalog;
    private final CmsDisplayTemplateService displayTemplateService;
    private final NavigationTreeService navigationTreeService;
    private final ContentRenderService contentRenderService;
    private final ObjectMapper objectMapper;

    /** Destino de «Impulsado por BlockTics» en el pie. Vacío = texto sin enlace (RULE-PAGE-005). */
    @org.springframework.beans.factory.annotation.Value("${blocktics.brand.url:}")
    private String brandUrl = "";

    public CmsPageViewController(SiteRepository siteRepository,
                                 PageRepository pageRepository,
                                 ContentRepository contentRepository) {
        this(siteRepository, pageRepository, contentRepository, null, null, null, new NavigationTreeService(null), null);
    }

    @Autowired
    public CmsPageViewController(SiteRepository siteRepository,
                                 PageRepository pageRepository,
                                 ContentRepository contentRepository,
                                 PageWidgetRenderService widgetRenderService,
                                 PageWidgetCatalog widgetCatalog,
                                 CmsDisplayTemplateService displayTemplateService,
                                 NavigationTreeService navigationTreeService,
                                 ContentRenderService contentRenderService) {
        this.siteRepository = siteRepository;
        this.pageRepository = pageRepository;
        this.contentRepository = contentRepository;
        this.widgetRenderService = widgetRenderService;
        this.widgetCatalog = widgetCatalog;
        this.displayTemplateService = displayTemplateService;
        this.navigationTreeService = navigationTreeService != null ? navigationTreeService : new NavigationTreeService(null);
        this.contentRenderService = contentRenderService;
        this.objectMapper = new ObjectMapper();
    }

    // Datos opcionales para los selectores del editor en la página (objetos, flujos y menús).
    // Antes solo los tenía el constructor de páginas separado; desde ADR-0056 fase 3 hay un único editor.
    private io.blocktics.platform.api.ObjectDataAPI objectDataAPI;
    private io.blocktics.platform.api.WorkflowDataAPI workflowDataAPI;
    private io.blocktics.apps.cms.service.CmsNavigationMenuService navigationMenuService;

    @Autowired(required = false)
    void setObjectDataAPI(io.blocktics.platform.api.ObjectDataAPI api) { this.objectDataAPI = api; }

    @Autowired(required = false)
    void setWorkflowDataAPI(io.blocktics.platform.api.WorkflowDataAPI api) { this.workflowDataAPI = api; }

    private io.blocktics.platform.security.AccessService access;

    @Autowired(required = false)
    void setAccess(io.blocktics.platform.security.AccessService access) { this.access = access; }

    /**
     * ADR-0057 §7: una página privada con {@code accessPermission} exige ese permiso en su sitio.
     * Las públicas y las privadas sin permiso no piden nada más que lo que ya pedía la ruta.
     */
    boolean canView(Page page) {
        if (page == null || Boolean.TRUE.equals(page.getIsPublic())) return true;
        String permission = page.getAccessPermission();
        if (permission == null || permission.isBlank()) return true;
        return access != null && access.can(permission, page.getSiteId());
    }

    private ModelAndView forbidden(Site site, String siteCode, Model model) {
        ModelAndView mav = new ModelAndView("cms/page-forbidden");
        mav.setStatus(HttpStatus.FORBIDDEN);
        mav.addObject("site", site);
        mav.addObject("siteCode", siteCode);
        mav.addObject("privateArea", true);
        mav.addObject("pageTitle", "Acceso restringido");
        return mav;
    }

    private io.blocktics.apps.cms.visits.VisitRecorder visitRecorder;

    /** Conteo de visitas a páginas públicas (ADR-0058). Opcional: sin él no se cuenta nada. */
    @Autowired(required = false)
    void setVisitRecorder(io.blocktics.apps.cms.visits.VisitRecorder visitRecorder) { this.visitRecorder = visitRecorder; }

    @Autowired(required = false)
    void setNavigationMenuService(io.blocktics.apps.cms.service.CmsNavigationMenuService service) { this.navigationMenuService = service; }

    // ── Raíz del portal: / → Página principal del sitio por defecto ──────────

    @GetMapping("/")
    public ModelAndView rootHome(@RequestParam(required = false, defaultValue = "false") boolean edit,
                                 Model model) {
        Optional<Site> defaultSite = resolveDefaultActiveSite();
        if (defaultSite.isEmpty()) {
            return new ModelAndView("redirect:/login");
        }
        String siteCode = defaultSite.get().getCode();
        if (siteCode == null || siteCode.isBlank()) {
            return new ModelAndView("redirect:/login");
        }
        return handleSiteHome(siteCode, edit, RouteVisibility.PUBLIC_ONLY, model);
    }

    private Optional<Site> resolveDefaultActiveSite() {
        List<Site> activeSites = siteRepository.findAll().stream()
                .filter(s -> s.getStatus() == Site.SiteStatus.ACTIVE)
                .toList();
        if (activeSites.isEmpty()) {
            return Optional.empty();
        }
        return activeSites.stream()
                .filter(s -> isDefaultSite(s))
                .findFirst()
                .or(() -> Optional.of(activeSites.get(0)));
    }

    private boolean isDefaultSite(Site site) {
        if (site == null || site.getConfig() == null) {
            return false;
        }
        Object flag = site.getConfig().get("isDefault");
        return Boolean.TRUE.equals(flag) || "true".equalsIgnoreCase(String.valueOf(flag));
    }

    // ── Rutas Públicas: /public/{siteCode}[/{slug}] ──────────────────────────

    @GetMapping({"/public", "/public/", "/p", "/p/"})
    public ModelAndView publicRootRedirect() {
        return new ModelAndView("redirect:/");
    }

    @GetMapping("/public/{siteCode}")
    public ModelAndView publicSiteHome(@PathVariable String siteCode,
                                       @RequestParam(required = false, defaultValue = "false") boolean edit,
                                       Model model) {
        return handleSiteHome(siteCode, edit, RouteVisibility.PUBLIC_ONLY, model);
    }

    @GetMapping("/public/{siteCode}/{slug}")
    public ModelAndView publicViewPage(@PathVariable String siteCode,
                                       @PathVariable String slug,
                                       @RequestParam(required = false, defaultValue = "false") boolean edit,
                                       Model model) {
        return handleViewPage(siteCode, slug, edit, RouteVisibility.PUBLIC_ONLY, model);
    }

    // ── Rutas Privadas: /private/{siteCode}[/{slug}] ─────────────────────────

    @GetMapping("/private/{siteCode}")
    public ModelAndView privateSiteHome(@PathVariable String siteCode,
                                        @RequestParam(required = false, defaultValue = "false") boolean edit,
                                        Model model) {
        return handleSiteHome(siteCode, edit, RouteVisibility.PRIVATE_ONLY, model);
    }

    @GetMapping("/private/{siteCode}/{slug}")
    public ModelAndView privateViewPage(@PathVariable String siteCode,
                                        @PathVariable String slug,
                                        @RequestParam(required = false, defaultValue = "false") boolean edit,
                                        Model model) {
        return handleViewPage(siteCode, slug, edit, RouteVisibility.PRIVATE_ONLY, model);
    }

    // ── Alias retrocompatible: /p/{siteCode}[/{slug}] ────────────────────────

    @GetMapping("/p/{siteCode}")
    public ModelAndView siteHome(@PathVariable String siteCode,
                                 @RequestParam(required = false, defaultValue = "false") boolean edit,
                                 Model model) {
        return handleSiteHome(siteCode, edit, RouteVisibility.LEGACY_ANY, model);
    }

    public ModelAndView siteHome(String siteCode, Model model) {
        return siteHome(siteCode, false, model);
    }

    @GetMapping("/p/{siteCode}/{slug}")
    public ModelAndView viewPage(@PathVariable String siteCode,
                                 @PathVariable String slug,
                                 @RequestParam(required = false, defaultValue = "false") boolean edit,
                                 Model model) {
        return handleViewPage(siteCode, slug, edit, RouteVisibility.LEGACY_ANY, model);
    }

    public ModelAndView viewPage(String siteCode, String slug, Model model) {
        return viewPage(siteCode, slug, false, model);
    }

    // ── Resolución compartida ────────────────────────────────────────────────

    private ModelAndView handleSiteHome(String siteCode,
                                        boolean edit,
                                        RouteVisibility routeVisibility,
                                        Model model) {
        boolean isAuthenticated = isCurrentUserAuthenticated();
        if (routeVisibility == RouteVisibility.PRIVATE_ONLY && !isAuthenticated) {
            return new ModelAndView("redirect:/login");
        }

        Optional<Site> siteOpt = resolveSiteByCode(siteCode);
        if (siteOpt.isEmpty()) {
            return notFound(model, "Sitio no encontrado: " + siteCode);
        }
        Site site = siteOpt.get();

        // 1. Priorizar página principal configurada explícitamente en site.config["homePageSlug"]
        Optional<Page> pageOpt = Optional.empty();
        if (site.getConfig() != null && site.getConfig().get("homePageSlug") != null) {
            String configuredSlug = site.getConfig().get("homePageSlug").toString().trim();
            if (!configuredSlug.isEmpty()) {
                Optional<Page> configured = pageRepository.findBySiteIdAndInstanceIdAndSlug(site.getId(), site.getInstanceId(), configuredSlug);
                if (configured.isPresent() && matchesRouteVisibility(configured.get(), site, routeVisibility, isAuthenticated)) {
                    pageOpt = configured;
                }
            }
        }

        // 2. Buscar páginas de inicio por slugs comunes dentro del conjunto correspondiente
        List<String> homeSlugs = List.of("inicio", "home", "index", "principal", "portada", "main");
        if (pageOpt.isEmpty()) {
            for (String homeSlug : homeSlugs) {
                Optional<Page> candidate = pageRepository.findBySiteIdAndInstanceIdAndSlug(site.getId(), site.getInstanceId(), homeSlug);
                if (candidate.isPresent() && matchesRouteVisibility(candidate.get(), site, routeVisibility, isAuthenticated)) {
                    pageOpt = candidate;
                    break;
                }
            }
        }

        List<Page> publishedPages = resolveNavPages(site, routeVisibility, isAuthenticated);

        if (pageOpt.isEmpty() && !publishedPages.isEmpty()) {
            if (publishedPages.size() == 1) {
                pageOpt = Optional.of(publishedPages.get(0));
            } else {
                pageOpt = publishedPages.stream()
                    .filter(p -> p.getParentPage() == null)
                    .min(Comparator.comparingInt(Page::getOrderIndex));
            }
        }

        if (pageOpt.isPresent()) {
            return renderPage(pageOpt.get(), site, siteCode, edit, routeVisibility, model);
        }

        List<Content> siteContents = contentRepository.findBySiteIdAndInstanceIdAndStatusAndArchivedFalseOrderByOrderIndexAsc(
            site.getId(), site.getInstanceId(), Content.ContentStatus.PUBLISHED
        ).stream().filter(Content::isShownToVisitors).toList();
        boolean isPrivateArea = routeVisibility == RouteVisibility.PRIVATE_ONLY;
        String basePath = resolveBasePath(siteCode, routeVisibility, !isPrivateArea);

        model.addAttribute("site", site);
        model.addAttribute("pages", publishedPages);
        model.addAttribute("contents", siteContents);
        model.addAttribute("siteCode", siteCode);
        model.addAttribute("pageBasePath", basePath);
        model.addAttribute("isPrivateArea", isPrivateArea);
        model.addAttribute("pageTitle", site.getName());
        model.addAttribute("isAuthenticated", isAuthenticated);
        return new ModelAndView("cms/site-index", model.asMap());
    }

    private ModelAndView handleViewPage(String siteCode,
                                        String slug,
                                        boolean edit,
                                        RouteVisibility routeVisibility,
                                        Model model) {
        boolean isAuthenticated = isCurrentUserAuthenticated();
        if (routeVisibility == RouteVisibility.PRIVATE_ONLY && !isAuthenticated) {
            return new ModelAndView("redirect:/login");
        }

        Optional<Site> siteOpt = resolveSiteByCode(siteCode);
        if (siteOpt.isEmpty()) {
            return notFound(model, "Sitio no encontrado: " + siteCode);
        }
        Site site = siteOpt.get();

        Optional<Page> pageOpt = pageRepository.findBySiteIdAndInstanceIdAndSlug(site.getId(), site.getInstanceId(), slug);
        if (pageOpt.isPresent()) {
            Page page = pageOpt.get();
            // En /public/** nunca exponer una página privada; en /private/** solo páginas privadas
            if (routeVisibility == RouteVisibility.PUBLIC_ONLY && Boolean.FALSE.equals(page.getIsPublic())) {
                return notFound(model, "Página no encontrada en espacio público: " + slug);
            }
            if (routeVisibility == RouteVisibility.PRIVATE_ONLY && Boolean.TRUE.equals(page.getIsPublic())) {
                return notFound(model, "Página no encontrada en espacio privado: " + slug);
            }
            return renderPage(page, site, siteCode, edit, routeVisibility, model);
        }

        // Contenido independiente (disponible en /public y /p)
        if (routeVisibility != RouteVisibility.PRIVATE_ONLY) {
            Optional<Content> contentOpt = contentRepository.findBySiteIdAndInstanceIdAndSlugAndArchivedFalse(site.getId(), site.getInstanceId(), slug);
            if (contentOpt.isPresent()) {
                Content content = contentOpt.get();
                // RULE-CONTENT-006: un borrador solo lo previsualiza quien puede editarlo
                // RULE-CONTENT-007: lo mismo para un contenido fuera de sus fechas
                boolean previewable = content.getStatus() == Content.ContentStatus.DRAFT
                        || content.getStatus() == Content.ContentStatus.PUBLISHED;
                if (content.isShownToVisitors() || (previewable && canPreviewContents(site))) {
                    return renderStandaloneContent(content, site, siteCode, routeVisibility, model);
                }
            }
        }

        return notFound(model, "Página o contenido no encontrado: " + slug);
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private boolean isCurrentUserEditorOrAdmin() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return false;
        }
        return auth.getAuthorities().stream()
                .map(a -> a.getAuthority())
                .anyMatch(role -> "ROLE_SUPER_ADMIN".equals(role)
                        || "ROLE_ADMIN".equals(role)
                        || "ROLE_EDITOR".equals(role));
    }

    private io.blocktics.platform.api.PlatformAPI platformAPI;
    private io.blocktics.platform.security.EffectiveAccessQuery effectiveAccess;
    private io.blocktics.apps.cms.service.CmsI18nService cmsI18nService;

    @Autowired(required = false)
    void setPlatformAPI(io.blocktics.platform.api.PlatformAPI platformAPI) { this.platformAPI = platformAPI; }

    @Autowired(required = false)
    void setEffectiveAccess(io.blocktics.platform.security.EffectiveAccessQuery effectiveAccess) { this.effectiveAccess = effectiveAccess; }

    @Autowired(required = false)
    void setCmsI18nService(io.blocktics.apps.cms.service.CmsI18nService cmsI18nService) { this.cmsI18nService = cmsI18nService; }

    /**
     * Área privada como aplicación de trabajo ({@code theme.privateLayout = app}): sus páginas privadas, los sitios de la
     * instancia donde el usuario puede ver alguna (para cambiar de sitio) y cómo se le presenta.
     */
    void addPrivateAppModel(Site site, Page page, Model model) {
        List<Map<String, Object>> nav = new ArrayList<>();
        for (Page p : resolveNavPages(site, RouteVisibility.PRIVATE_ONLY, true)) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("title", p.getTitle());
            item.put("href", "/private/" + site.getCode() + "/" + p.getSlug());
            item.put("active", p.getId() != null && p.getId().equals(page.getId()));
            item.put("icon", privateIcon(p.getSlug()));
            nav.add(item);
        }
        model.addAttribute("privateNav", nav);

        List<Map<String, Object>> sites = new ArrayList<>();
        for (Site s : siteRepository.findAll()) {
            if (s.getStatus() != Site.SiteStatus.ACTIVE || !java.util.Objects.equals(s.getInstanceId(), site.getInstanceId())) continue;
            List<Page> pages = resolveNavPages(s, RouteVisibility.PRIVATE_ONLY, true);
            if (pages.isEmpty()) continue;
            Page target = pages.stream().filter(p -> p.getSlug() != null && p.getSlug().equals(page.getSlug()))
                .findFirst().orElse(pages.get(0));
            SiteThemeConfig t = SiteThemeConfig.fromSite(s);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", s.getName());
            item.put("href", "/private/" + s.getCode() + "/" + target.getSlug());
            item.put("current", s.getId().equals(site.getId()));
            item.put("logoUrl", t.logoUrl());
            item.put("color", t.primaryColor());
            item.put("main", isDefaultSite(s));
            sites.add(item);
        }
        sites.sort(java.util.Comparator.comparing((Map<String, Object> m) -> !Boolean.TRUE.equals(m.get("main")))
            .thenComparing(m -> String.valueOf(m.get("name")), String.CASE_INSENSITIVE_ORDER));
        model.addAttribute("privateSites", sites);

        String name = null;
        List<String> roles = List.of();
        try {
            if (platformAPI != null) {
                var user = platformAPI.currentUser();
                if (user != null) {
                    name = user.username();
                    if (effectiveAccess != null) {
                        var profile = effectiveAccess.profile(user.id(), site.getId());
                        if (profile.displayName() != null) name = profile.displayName();
                        roles = profile.roleLabels();
                    }
                }
            }
        } catch (RuntimeException e) {
            log.debug("Sin perfil para el área privada: {}", e.toString());
        }
        if (name == null) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            name = auth != null ? auth.getName() : "";
        }
        model.addAttribute("privateUserName", name);
        model.addAttribute("privateUserRoles", String.join(" · ", roles));
        String initials = java.util.Arrays.stream(name.trim().split("\\s+")).filter(w -> !w.isEmpty()).limit(2)
            .map(w -> w.substring(0, 1).toUpperCase(java.util.Locale.ROOT)).collect(java.util.stream.Collectors.joining());
        model.addAttribute("privateUserInitials", initials.isEmpty() ? "·" : initials);
    }

    /** Icono del menú privado según la página. */
    static String privateIcon(String slug) {
        String s = slug == null ? "" : slug.toLowerCase(java.util.Locale.ROOT);
        if (s.contains("tablero") || s.contains("dashboard") || s.contains("resumen")) return "chart";
        if (s.contains("pedido") || s.contains("orden")) return "orders";
        if (s.contains("producto") || s.contains("catalogo") || s.contains("inventario")) return "box";
        if (s.contains("reporte") || s.contains("informe")) return "report";
        if (s.contains("cliente")) return "people";
        return "page";
    }

    private void countVisit(Site site, Page page) {
        if (visitRecorder == null) return;
        try {
            var attrs = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
            if (attrs instanceof org.springframework.web.context.request.ServletRequestAttributes sra) {
                visitRecorder.record(site.getInstanceId(), site.getId(), page.getSlug(), sra.getRequest());
            }
        } catch (RuntimeException e) {
            log.debug("No se pudo contar la visita: {}", e.toString());
        }
    }

    private boolean isCurrentUserAuthenticated() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken);
    }

    /** RULE-CONTENT-006: para quien no puede editar las páginas del sitio solo existen las publicadas. */
    private boolean isPublishedOrPreview(Page page, Site site) {
        return page.getStatus() == Page.PageStatus.PUBLISHED
            || (belongsToCurrentTenant(site) && access != null && access.can("cms:pages:write", site.getId()));
    }

    private boolean canPreviewContents(Site site) {
        return belongsToCurrentTenant(site) && access != null
            && (access.can("cms:content:write", site.getId()) || access.can("cms:content:publish", site.getId()));
    }

    /** Un permiso global vale para todos los sitios de su instancia, pero no para los de otra. */
    private boolean belongsToCurrentTenant(Site site) {
        if (platformAPI == null || !isCurrentUserAuthenticated()) return false;
        try {
            return java.util.Objects.equals(platformAPI.currentTenant().instanceId(), site.getInstanceId());
        } catch (IllegalStateException e) {
            return false;
        }
    }

    private boolean matchesRouteVisibility(Page page, Site site, RouteVisibility routeVisibility, boolean isAuthenticated) {
        if (!isPublishedOrPreview(page, site)) return false;
        boolean isPublic = Boolean.TRUE.equals(page.getIsPublic());
        return switch (routeVisibility) {
            case PUBLIC_ONLY -> isPublic;
            case PRIVATE_ONLY -> !isPublic && isAuthenticated && canView(page);
            case LEGACY_ANY -> isPublic || (isAuthenticated && canView(page));
        };
    }

    private List<Page> resolveNavPages(Site site, RouteVisibility routeVisibility, boolean isAuthenticated) {
        List<Page> raw = switch (routeVisibility) {
            case PUBLIC_ONLY -> pageRepository.findBySiteIdAndInstanceIdAndIsPublishedAndIsPublic(
                site.getId(), site.getInstanceId(), true, true);
            case PRIVATE_ONLY -> pageRepository.findBySiteIdAndInstanceIdAndIsPublishedAndIsPublic(
                site.getId(), site.getInstanceId(), true, false);
            case LEGACY_ANY -> isAuthenticated
                ? pageRepository.findBySiteIdAndInstanceIdAndIsPublished(site.getId(), site.getInstanceId(), true)
                : pageRepository.findBySiteIdAndInstanceIdAndIsPublishedAndIsPublic(site.getId(), site.getInstanceId(), true, true);
        };
        if (raw == null || raw.isEmpty()) return List.of();
        // ADR-0057 §7: el menú omite las páginas a las que no tiene acceso.
        return raw.stream().filter(this::canView).sorted(NavigationTreeService.PAGE_NAV_COMPARATOR).toList();
    }

    private String resolveBasePath(String siteCode, RouteVisibility routeVisibility, boolean isPublicPage) {
        return switch (routeVisibility) {
            case PUBLIC_ONLY -> "/public/" + siteCode;
            case PRIVATE_ONLY -> "/private/" + siteCode;
            case LEGACY_ANY -> (isPublicPage ? "/public/" : "/private/") + siteCode;
        };
    }

    private Optional<Site> resolveSiteByCode(String siteCode) {
        Optional<Site> byDomain = siteRepository.findByDomain(siteCode)
            .filter(site -> site.getStatus() == Site.SiteStatus.ACTIVE);
        if (byDomain.isPresent()) return byDomain;

        List<Site> matches = siteRepository.findByCodeAndStatus(siteCode, Site.SiteStatus.ACTIVE);
        return matches.size() == 1 ? Optional.of(matches.get(0)) : Optional.empty();
    }

    private ModelAndView renderPage(Page page,
                                    Site site,
                                    String siteCode,
                                    boolean editRequested,
                                    RouteVisibility routeVisibility,
                                    Model model) {
        boolean isAuthenticated = isCurrentUserAuthenticated();
        boolean isPrivatePage = Boolean.FALSE.equals(page.getIsPublic());

        if (isPrivatePage && !isAuthenticated) {
            log.debug("Redirigiendo visitante anónimo a /login para acceder a página privada: siteCode={}, slug={}", siteCode, page.getSlug());
            return new ModelAndView("redirect:/login");
        }
        if (!isPublishedOrPreview(page, site)) {
            return notFound(model, "Página sin publicar: " + page.getSlug());
        }
        if (!canView(page)) {
            return forbidden(site, siteCode, model);
        }

        boolean isDraft = page.getStatus() == Page.PageStatus.DRAFT;
        if (!isPrivatePage && !isAuthenticated && !isDraft && !editRequested) countVisit(site, page);
        List<Page> sitePages = resolveNavPages(site, routeVisibility, isAuthenticated);

        boolean canEdit = isCurrentUserEditorOrAdmin() && belongsToCurrentTenant(site);
        boolean initialEditMode = canEdit && editRequested;

        boolean hasLayoutZones = false;
        boolean hasAnyWidgets = false;
        boolean hasNavWidget = false;
        boolean hasFooterWidget = false;
        Map<String, List<Content>> zoneContents = new LinkedHashMap<>();
        Map<String, List<RenderedWidgetBlock>> zoneWidgets = new LinkedHashMap<>();
        List<RenderedSection> renderedSections = new ArrayList<>();
        Set<Content> allResolvedContents = new LinkedHashSet<>();
        String activeLocale = site.getLocale() != null ? site.getLocale() : "es";
        Map<String, String> alternateLocaleUrls = Map.of();
        io.blocktics.apps.cms.domain.PageTranslation activeTranslation = null;
        if (cmsI18nService != null) {
            activeLocale = resolveActiveLocale(site);
            alternateLocaleUrls = alternateUrls(site);
            activeTranslation = cmsI18nService.findPageTranslation(page.getId(), activeLocale, site.getLocale()).orElse(null);
        }

        String effectiveDescription = (activeTranslation != null && activeTranslation.getDescription() != null && !activeTranslation.getDescription().isBlank())
                ? activeTranslation.getDescription()
                : page.getDescription();
        String layoutData = (activeTranslation != null && activeTranslation.getLayoutData() != null && !activeTranslation.getLayoutData().isBlank())
                ? activeTranslation.getLayoutData()
                : page.getLayoutData();
        String effectiveTitle = (activeTranslation != null && activeTranslation.getTitle() != null && !activeTranslation.getTitle().isBlank())
                ? activeTranslation.getTitle()
                : page.getTitle();
        String effectiveSeoData = (activeTranslation != null && activeTranslation.getSeoData() != null && !activeTranslation.getSeoData().isBlank())
                ? activeTranslation.getSeoData()
                : page.getSeoData();
        PageLayoutDto parsedLayoutDto = null;
        String pageBasePath = resolveBasePath(siteCode, routeVisibility, !isPrivatePage);

        if (layoutData != null && layoutData.trim().startsWith("{")
                && (layoutData.contains("\"sections\"") || layoutData.contains("\"zones\""))) {
            try {
                parsedLayoutDto = objectMapper.readValue(layoutData, PageLayoutDto.class);
                Set<UUID> allContentIds = parsedLayoutDto.collectAllContentIds();
                Map<UUID, Content> contentMap = new HashMap<>();
                if (!allContentIds.isEmpty()) {
                    List<Content> fetchedContents = new ArrayList<>(
                        contentRepository.findBySiteIdAndInstanceIdAndIdInAndArchivedFalse(site.getId(), site.getInstanceId(), allContentIds)
                    );
                    if (fetchedContents.size() < allContentIds.size()) {
                        List<Content> globalFetched = contentRepository.findByInstanceIdAndSiteIdIsNullAndIdInAndArchivedFalse(
                            site.getInstanceId(), allContentIds
                        );
                        if (globalFetched != null) {
                            fetchedContents.addAll(globalFetched);
                        }
                    }
                    for (Content c : fetchedContents) {
                        if (!Boolean.TRUE.equals(c.getArchived()) && (isDraft || canEdit || c.getStatus() == Content.ContentStatus.PUBLISHED)
                                && (canEdit || c.visibilityWindow().visibleToday())) {
                            contentMap.put(c.getId(), c);
                        }
                    }
                }

                // Renderizar secciones dinámicas (nativas o convertidas automáticamente desde zonas legadas)
                List<PageLayoutDto.LayoutSectionDto> resolvedSecs = parsedLayoutDto.resolvedSections();
                for (PageLayoutDto.LayoutSectionDto sec : resolvedSecs) {
                    // RULE-CONTENT-007: quien edita recibe la sección para no perderla al guardar la página
                    if (!canEdit && !sec.visibilityWindow().visibleToday()) continue;
                    boolean contentHidden = false;
                    List<RenderedSlot> renderedSlots = new ArrayList<>();
                    int colCount = sec.columnCount();
                    for (int sIdx = 0; sIdx < colCount; sIdx++) {
                        // Bloques de la columna o, si está dividida, los de cada columna de sus filas
                        List<PageLayoutDto.LayoutRowDto> rowConfigs = sec.rowsOf(sIdx);
                        List<RenderedRow> rows = new ArrayList<>();
                        List<RenderedSectionBlock> columnBlocks = new ArrayList<>();
                        record Target(List<PageLayoutDto.LayoutItemDto> items, List<RenderedSectionBlock> blocks) {}
                        List<Target> targets = new ArrayList<>();
                        if (sIdx < sec.getSlots().size() && sec.getSlots().get(sIdx) != null) {
                            targets.add(new Target(sec.getSlots().get(sIdx), columnBlocks));
                        }
                        for (PageLayoutDto.LayoutRowDto row : rowConfigs) {
                            row.ensureSlots();
                            List<RenderedSlot> rowSlots = new ArrayList<>();
                            for (int rIdx = 0; rIdx < row.columnCount(); rIdx++) {
                                List<RenderedSectionBlock> rowBlocks = new ArrayList<>();
                                rowSlots.add(new RenderedSlot(rIdx, row.slotColSpanClass(rIdx), rowBlocks, List.of()));
                                if (row.getSlots().get(rIdx) != null) targets.add(new Target(row.getSlots().get(rIdx), rowBlocks));
                            }
                            rows.add(new RenderedRow(row, rowSlots));
                        }
                        for (Target target : targets) {
                            List<RenderedSectionBlock> blocks = target.blocks();
                            for (PageLayoutDto.LayoutItemDto item : target.items()) {
                                if (item == null) continue;
                                if (item.isWidget() && widgetRenderService != null) {
                                    String html = widgetRenderService.renderWidget(
                                            item, site, page, sitePages, pageBasePath, isAuthenticated, activeLocale
                                    );
                                    if (!html.isBlank()) {
                                        String cfgJson = item.getConfig() != null
                                                ? objectMapper.writeValueAsString(item.getConfig())
                                                : "{}";
                                        RenderedWidgetBlock wb = new RenderedWidgetBlock(
                                                item.getWidgetCode(),
                                                item.getTitle() != null ? item.getTitle() : item.getWidgetCode(),
                                                item.getDisplayTemplateId() != null ? item.getDisplayTemplateId().toString() : "",
                                                cfgJson,
                                                html
                                        );
                                        blocks.add(new RenderedSectionBlock("widget", null, wb));
                                        hasAnyWidgets = true;
                                        if ("site-nav".equalsIgnoreCase(item.getWidgetCode())) {
                                            Object orient = item.getConfig() != null ? item.getConfig().get("orientation") : null;
                                            if (orient == null || !"vertical".equalsIgnoreCase(orient.toString())) {
                                                hasNavWidget = true;
                                            }
                                        } else if ("site-footer".equalsIgnoreCase(item.getWidgetCode())) {
                                            hasFooterWidget = true;
                                        }
                                    }
                                } else if (item.getId() != null && contentMap.containsKey(item.getId())) {
                                    Content c = contentMap.get(item.getId());
                                    allResolvedContents.add(c);
                                    blocks.add(new RenderedSectionBlock("content", c, null));
                                } else if (item.getId() != null) {
                                    contentHidden = true;
                                }
                            }
                        }
                        renderedSlots.add(new RenderedSlot(sIdx, sec.slotColSpanClass(sIdx), columnBlocks, rows));
                    }
                    String bgJson = objectMapper.writeValueAsString(sec.getBackground());
                    RenderedSection rendered = new RenderedSection(sec, bgJson, renderedSlots);
                    // Si todo su contenido está oculto, el visitante no debe ver una franja vacía
                    if (canEdit || !contentHidden || !rendered.isEmpty()) renderedSections.add(rendered);
                }

                // Mantener atributos legados de zonas para retrocompatibilidad
                if (parsedLayoutDto.getZones() != null) {
                    for (Map.Entry<String, List<PageLayoutDto.LayoutItemDto>> entry : parsedLayoutDto.getZones().entrySet()) {
                        List<Content> zoneList = new ArrayList<>();
                        List<RenderedWidgetBlock> widgetList = new ArrayList<>();
                        if (entry.getValue() != null) {
                            for (PageLayoutDto.LayoutItemDto item : entry.getValue()) {
                                if (item == null) continue;
                                if (item.isWidget() && widgetRenderService != null) {
                                    String html = widgetRenderService.renderWidget(
                                            item, site, page, sitePages, pageBasePath, isAuthenticated, activeLocale
                                    );
                                    if (!html.isBlank()) {
                                        String cfgJson = item.getConfig() != null
                                                ? objectMapper.writeValueAsString(item.getConfig())
                                                : "{}";
                                        widgetList.add(new RenderedWidgetBlock(
                                                item.getWidgetCode(),
                                                item.getTitle() != null ? item.getTitle() : item.getWidgetCode(),
                                                item.getDisplayTemplateId() != null ? item.getDisplayTemplateId().toString() : "",
                                                cfgJson,
                                                html
                                        ));
                                    }
                                } else if (item.getId() != null && contentMap.containsKey(item.getId())) {
                                    Content c = contentMap.get(item.getId());
                                    allResolvedContents.add(c);
                                    zoneList.add(c);
                                }
                            }
                        }
                        zoneContents.put(entry.getKey(), zoneList);
                        zoneWidgets.put(entry.getKey(), widgetList);
                    }
                }
                hasLayoutZones = parsedLayoutDto.hasSections()
                        || (parsedLayoutDto.getZones() != null && !parsedLayoutDto.getZones().isEmpty());
            } catch (Exception e) {
                log.warn("No se pudo parsear layoutData JSON para la página {}: {}", page.getId(), e.getMessage());
            }
        }

        Integer mainRatio = (parsedLayoutDto != null && parsedLayoutDto.getMainRatio() != null) ? parsedLayoutDto.getMainRatio() : 67;
        Integer sidebarRatio = (parsedLayoutDto != null && parsedLayoutDto.getSidebarRatio() != null) ? parsedLayoutDto.getSidebarRatio() : (100 - mainRatio);
        String containerWidth = (parsedLayoutDto != null && parsedLayoutDto.getContainerWidth() != null) ? parsedLayoutDto.getContainerWidth() : "boxed";
        String columnSplit = (parsedLayoutDto != null && parsedLayoutDto.getColumnSplit() != null) ? parsedLayoutDto.getColumnSplit() : "67-33";

        List<Content> fallbackContents;
        if (isDraft) {
            fallbackContents = contentRepository.findByPageIdAndArchivedFalseOrderByOrderIndexAsc(page.getId());
        } else {
            fallbackContents = contentRepository.findByPageIdAndStatusAndArchivedFalseOrderByOrderIndexAsc(page.getId(), Content.ContentStatus.PUBLISHED);
        }
        if (!canEdit) {
            fallbackContents = fallbackContents.stream().filter(c -> c.visibilityWindow().visibleToday()).toList();
        }

        if (!hasLayoutZones && !fallbackContents.isEmpty() && canEdit) {
            zoneContents.put("main", new ArrayList<>(fallbackContents));
            allResolvedContents.addAll(fallbackContents);
            PageLayoutDto.LayoutSectionDto defaultSec = new PageLayoutDto.LayoutSectionDto();
            defaultSec.setId("sec-main");
            defaultSec.setName("Sección Principal");
            defaultSec.setWidth("full");
            defaultSec.setContentWidth("boxed");
            defaultSec.setColumns("100");
            List<RenderedSectionBlock> blocks = fallbackContents.stream()
                    .map(c -> new RenderedSectionBlock("content", c, null))
                    .toList();
            String bgJson = "{}";
            try { bgJson = objectMapper.writeValueAsString(defaultSec.getBackground()); } catch (Exception ignored) {}
            renderedSections.add(new RenderedSection(defaultSec, bgJson, List.of(new RenderedSlot(0, "", blocks, List.of()))));
        }

        List<Content> availableContents = Collections.emptyList();
        List<?> availableWidgets = Collections.emptyList();
        Map<String, ?> availableWidgetsByCategory = Collections.emptyMap();
        String widgetsJson = "[]";
        String displayTemplatesJson = "[]";
        if (canEdit) {
            List<Content> found = contentRepository.findForSiteIncludingGlobal(site.getId(), site.getInstanceId());
            availableContents = found != null ? found : Collections.emptyList();
            if (widgetCatalog != null) {
                availableWidgets = widgetCatalog.findAll();
                availableWidgetsByCategory = widgetCatalog.findAllGroupedByCategory();
                try {
                    widgetsJson = objectMapper.writeValueAsString(widgetCatalog.findAllWithLegacy());
                } catch (Exception e) {
                    log.warn("No se pudo serializar catálogo de widgets: {}", e.getMessage());
                }
            }
            if (displayTemplateService != null) {
                try {
                    List<CmsDisplayTemplate> activeAdts = displayTemplateService.findActiveForSite(site.getId(), null);
                    List<Map<String, Object>> adtSummaries = activeAdts.stream()
                            .map(t -> {
                                Map<String, Object> m = new HashMap<>();
                                m.put("id", t.getId().toString());
                                m.put("name", t.getName());
                                m.put("widgetCode", t.getWidgetCode());
                                m.put("isDefault", Boolean.TRUE.equals(t.getIsDefault()));
                                return m;
                            })
                            .toList();
                    displayTemplatesJson = objectMapper.writeValueAsString(adtSummaries);
                } catch (Exception e) {
                    log.warn("No se pudo serializar plantillas ADT: {}", e.getMessage());
                }
            }
        }

        List<Map<String, Object>> headerNavTree = navigationTreeService != null
                ? navigationTreeService.buildNavNodes(site, page, sitePages, pageBasePath, Map.of("source", "pages", "rootMode", "root", "maxDepth", "2"))
                : List.of();

        model.addAttribute("page", page);
        model.addAttribute("parentPage", resolveParentPage(page, site, isAuthenticated));
        model.addAttribute("safeLayoutHtml", io.blocktics.apps.cms.security.CmsHtmlSanitizer.sanitizeHtml(page.getLayoutData()));
        model.addAttribute("site", site);
        model.addAttribute("siteCode", siteCode);
        model.addAttribute("pageBasePath", pageBasePath);
        model.addAttribute("pageTitle", effectiveTitle);
        model.addAttribute("pageDescription", effectiveDescription);
        model.addAttribute("siteDescription", SiteThemeConfig.siteDescription(site, activeLocale));
        model.addAttribute("pageSeo", io.blocktics.apps.cms.dto.PageSeo.parse(effectiveSeoData));
        model.addAttribute("activeLocale", activeLocale);
        model.addAttribute("supportedLocales", site.supportedLocaleList());
        model.addAttribute("alternateLocaleUrls", alternateLocaleUrls);
        model.addAttribute("isDraft", isDraft);
        model.addAttribute("sitePages", sitePages);
        Map<String, String> navTitles = cmsI18nService != null
                ? cmsI18nService.pageTitlesBySlug(sitePages, activeLocale, site.getLocale())
                : Map.of();
        io.blocktics.apps.cms.widget.NavigationTreeService.localizeTitles(headerNavTree, navTitles);
        model.addAttribute("headerNavTree", headerNavTree);
        model.addAttribute("navTitles", navTitles);
        model.addAttribute("chromeLabels", CmsChromeLabels.forLocale(activeLocale));
        model.addAttribute("brandUrl", brandUrl);
        addChromeNavModel(model, sitePages, alternateLocaleUrls, activeLocale);
        model.addAttribute("isPrivatePage", isPrivatePage);
        model.addAttribute("isAuthenticated", isAuthenticated);
        boolean privateApp = isPrivatePage && isAuthenticated && SiteThemeConfig.fromSite(site).privateApp();
        model.addAttribute("privateApp", privateApp);
        if (privateApp) addPrivateAppModel(site, page, model);

        model.addAttribute("canEdit", canEdit);
        model.addAttribute("initialEditMode", initialEditMode);
        model.addAttribute("availableContents", availableContents);
        model.addAttribute("availableWidgets", availableWidgets);
        model.addAttribute("availableWidgetsByCategory", availableWidgetsByCategory);
        model.addAttribute("widgetsJson", widgetsJson);
        model.addAttribute("displayTemplatesJson", displayTemplatesJson);
        String publishedObjectsJson = "[]", publishedWorkflowsJson = "[]", siteMenusJson = "[]", editorPagesJson = "[]";
        if (canEdit) {
            try {
                if (objectDataAPI != null) publishedObjectsJson = objectMapper.writeValueAsString(objectDataAPI.listPublishedObjects());
                if (workflowDataAPI != null) publishedWorkflowsJson = objectMapper.writeValueAsString(workflowDataAPI.listPublishedWorkflows());
                if (navigationMenuService != null) {
                    siteMenusJson = objectMapper.writeValueAsString(navigationMenuService.findAll().stream()
                        .filter(menu -> menu.getSiteId() == null || site.getId().equals(menu.getSiteId()))
                        .map(menu -> Map.of("code", menu.getCode(), "name", menu.getName()))
                        .toList());
                }
                editorPagesJson = objectMapper.writeValueAsString(pageRepository.findBySiteId(site.getId()).stream()
                    .map(p -> Map.of("slug", p.getSlug() != null ? p.getSlug() : "", "title", p.getTitle() != null ? p.getTitle() : ""))
                    .toList());
            } catch (Exception e) {
                log.warn("No se pudieron preparar los selectores del editor: {}", e.getMessage());
            }
        }
        model.addAttribute("publishedObjectsJson", publishedObjectsJson);
        model.addAttribute("publishedWorkflowsJson", publishedWorkflowsJson);
        model.addAttribute("siteMenusJson", siteMenusJson);
        model.addAttribute("editorPagesJson", editorPagesJson);
        model.addAttribute("currentLayoutJson", page.getLayoutData() != null ? page.getLayoutData() : "{}");

        model.addAttribute("mainRatio", mainRatio);
        model.addAttribute("sidebarRatio", sidebarRatio);
        model.addAttribute("containerWidth", containerWidth);
        model.addAttribute("columnSplit", columnSplit);

        boolean hasAnySectionContent = renderedSections.stream().anyMatch(s -> !s.isEmpty());
        model.addAttribute("renderedSections", renderedSections);
        model.addAttribute("hasAnySectionContent", hasAnySectionContent);
        model.addAttribute("hasLayoutZones", hasLayoutZones);
        model.addAttribute("hasAnyWidgets", hasAnyWidgets);
        model.addAttribute("hasNavWidget", hasNavWidget);
        model.addAttribute("hasFooterWidget", hasFooterWidget);
        model.addAttribute("siteTheme", SiteThemeConfig.fromSite(site, activeLocale));
        model.addAttribute("heroContents", zoneContents.getOrDefault("hero", Collections.emptyList()));
        model.addAttribute("mainContents", zoneContents.getOrDefault("main", Collections.emptyList()));
        model.addAttribute("sidebarContents", zoneContents.getOrDefault("sidebar", Collections.emptyList()));
        model.addAttribute("footerContents", zoneContents.getOrDefault("footer", Collections.emptyList()));
        model.addAttribute("heroWidgets", zoneWidgets.getOrDefault("hero", Collections.emptyList()));
        model.addAttribute("mainWidgets", zoneWidgets.getOrDefault("main", Collections.emptyList()));
        model.addAttribute("sidebarWidgets", zoneWidgets.getOrDefault("sidebar", Collections.emptyList()));
        model.addAttribute("footerWidgets", zoneWidgets.getOrDefault("footer", Collections.emptyList()));
        Map<UUID, String> contentTitles = new HashMap<>();
        Map<UUID, String> contentExcerpts = new HashMap<>();
        Map<UUID, String> contentCategories = new HashMap<>();
        if (cmsI18nService != null) {
            for (Content c : allResolvedContents) {
                cmsI18nService.findContentTranslation(c.getId(), activeLocale, site.getLocale()).ifPresent(tr -> {
                    if (tr.getSummary() != null && !tr.getSummary().isBlank()) contentExcerpts.put(c.getId(), tr.getSummary());
                    String category = io.blocktics.apps.cms.service.CmsI18nService.categoryLabel(c, tr);
                    if (category != null) contentCategories.put(c.getId(), category);
                });
            }
        }
        model.addAttribute("contentExcerpts", contentExcerpts);
        model.addAttribute("contentCategories", contentCategories);
        Map<UUID, String> renderedContents = buildRenderedContents(zoneContents, allResolvedContents, fallbackContents,
                activeLocale, site.getLocale(), contentTitles);
        model.addAttribute("renderedContents", renderedContents);
        model.addAttribute("contentTitles", contentTitles);
        model.addAttribute("contents", fallbackContents);

        return new ModelAndView(VIEW_PAGE, model.asMap());
    }

    /**
     * Renderiza los contenidos de la página. Con {@code activeLocale} distinto del idioma del sitio usa la
     * traducción de cada contenido (campos {@code data}, título y cuerpo) y deja en {@code titlesOut} los
     * títulos traducidos.
     */
    private Map<UUID, String> buildRenderedContents(Map<String, List<Content>> zoneContents,
                                                    Collection<Content> sectionContents,
                                                    List<Content> fallbackContents,
                                                    String activeLocale,
                                                    String defaultLocale,
                                                    Map<UUID, String> titlesOut) {
        Map<UUID, String> rendered = new HashMap<>();
        if (contentRenderService == null) {
            return rendered;
        }
        List<Content> all = new ArrayList<>();
        if (zoneContents != null) {
            zoneContents.values().stream().filter(Objects::nonNull).forEach(all::addAll);
        }
        if (sectionContents != null) all.addAll(sectionContents);
        if (fallbackContents != null) all.addAll(fallbackContents);
        for (Content c : all) {
            if (c == null || c.getId() == null || rendered.containsKey(c.getId())) continue;
            io.blocktics.apps.cms.domain.ContentTranslation tr = (cmsI18nService != null && activeLocale != null)
                    ? cmsI18nService.findContentTranslation(c.getId(), activeLocale, defaultLocale).orElse(null)
                    : null;
            rendered.put(c.getId(), contentRenderService.renderContent(c, tr));
            if (tr != null && tr.getTitle() != null && !tr.getTitle().isBlank()) {
                titlesOut.put(c.getId(), tr.getTitle());
            }
        }
        return rendered;
    }

    /** Idioma del visitante; {@code ?lang=} queda recordado en una cookie. */
    private String resolveActiveLocale(Site site) {
        if (!(org.springframework.web.context.request.RequestContextHolder.getRequestAttributes()
                instanceof org.springframework.web.context.request.ServletRequestAttributes attrs)) {
            return cmsI18nService.resolveLocale(site, null, null);
        }
        String requested = attrs.getRequest().getParameter("lang");
        String locale = cmsI18nService.resolveLocale(site, requested, attrs.getRequest());
        attrs.getRequest().setAttribute(CmsLocaleResolver.ACTIVE_LOCALE, Locale.forLanguageTag(locale.replace('_', '-')));
        if (requested != null && !requested.isBlank() && attrs.getResponse() != null) {
            jakarta.servlet.http.Cookie cookie = new jakarta.servlet.http.Cookie(
                    io.blocktics.apps.cms.service.CmsI18nService.LOCALE_COOKIE, locale);
            cookie.setPath("/");
            cookie.setHttpOnly(true);
            cookie.setMaxAge(60 * 60 * 24 * 180);
            attrs.getResponse().addCookie(cookie);
        }
        return locale;
    }

    private Map<String, String> alternateUrls(Site site) {
        var attrs = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        String path = attrs instanceof org.springframework.web.context.request.ServletRequestAttributes sra
                ? sra.getRequest().getRequestURI() : "/";
        return cmsI18nService.buildAlternateUrls(site, path);
    }

    /**
     * Página padre para el enlace «Volver a…». Se lee aparte porque {@code page.parentPage} es LAZY y la plantilla se
     * procesa sin sesión de Hibernate ({@code open-in-view: false}). A un visitante anónimo no se le muestra una página
     * privada, ni siquiera su título.
     */
    private Page resolveParentPage(Page page, Site site, boolean isAuthenticated) {
        if (page.getParentPage() == null) return null;
        return pageRepository.findByIdAndInstanceId(page.getParentPage().getId(), site.getInstanceId())
            .filter(parent -> isAuthenticated || Boolean.TRUE.equals(parent.getIsPublic()))
            .filter(parent -> isPublishedOrPreview(parent, site))
            .orElse(null);
    }

    private ModelAndView renderStandaloneContent(Content content,
                                                 Site site,
                                                 String siteCode,
                                                 RouteVisibility routeVisibility,
                                                 Model model) {
        boolean isAuthenticated = isCurrentUserAuthenticated();
        boolean isDraft = content.getStatus() == Content.ContentStatus.DRAFT;
        List<Page> sitePages = resolveNavPages(site, routeVisibility, isAuthenticated);

        String activeLocale = site.getLocale() != null ? site.getLocale() : "es";
        Map<String, String> alternateLocaleUrls = Map.of();
        Map<String, String> navTitles = Map.of();
        io.blocktics.apps.cms.domain.ContentTranslation translation = null;
        if (cmsI18nService != null) {
            activeLocale = resolveActiveLocale(site);
            alternateLocaleUrls = alternateUrls(site);
            navTitles = cmsI18nService.pageTitlesBySlug(sitePages, activeLocale, site.getLocale());
            translation = cmsI18nService.findContentTranslation(content.getId(), activeLocale, site.getLocale()).orElse(null);
        }
        boolean translatedTitle = translation != null && translation.getTitle() != null && !translation.getTitle().isBlank();
        boolean translatedExcerpt = translation != null && translation.getSummary() != null && !translation.getSummary().isBlank();
        String title = translatedTitle ? translation.getTitle() : content.getTitle();
        String excerpt = translatedExcerpt ? translation.getSummary() : content.getExcerpt();
        String category = io.blocktics.apps.cms.service.CmsI18nService.categoryLabel(content, translation);

        Page virtualPage = new Page();
        virtualPage.setTitle(content.getTitle());
        virtualPage.setSlug(content.getSlug());
        virtualPage.setDescription(content.getExcerpt());
        virtualPage.setIsPublic(true);
        virtualPage.setIsPublished(content.getStatus() == Content.ContentStatus.PUBLISHED);
        virtualPage.setStatus(isDraft ? Page.PageStatus.DRAFT : Page.PageStatus.PUBLISHED);

        String pageBasePath = resolveBasePath(siteCode, routeVisibility, true);
        List<Map<String, Object>> headerNavTree = navigationTreeService != null
                ? navigationTreeService.buildNavNodes(site, virtualPage, sitePages, pageBasePath, Map.of("source", "pages", "rootMode", "root", "maxDepth", "2"))
                : List.of();

        io.blocktics.apps.cms.widget.NavigationTreeService.localizeTitles(headerNavTree, navTitles);
        model.addAttribute("page", virtualPage);
        model.addAttribute("contents", List.of(content));
        Map<UUID, String> contentTitles = new HashMap<>();
        model.addAttribute("renderedContents", buildRenderedContents(null, null, List.of(content), activeLocale, site.getLocale(), contentTitles));
        model.addAttribute("contentTitles", contentTitles);
        model.addAttribute("contentExcerpts", excerpt != null && content.getId() != null ? Map.of(content.getId(), excerpt) : Map.of());
        model.addAttribute("contentCategories", category != null && content.getId() != null ? Map.of(content.getId(), category) : Map.of());
        model.addAttribute("renderedSections", List.of());
        model.addAttribute("hasAnySectionContent", false);
        model.addAttribute("hasLayoutZones", false);
        model.addAttribute("hasAnyWidgets", false);
        model.addAttribute("hasNavWidget", false);
        model.addAttribute("hasFooterWidget", false);
        model.addAttribute("siteTheme", SiteThemeConfig.fromSite(site, activeLocale));
        model.addAttribute("sitePages", sitePages);
        model.addAttribute("headerNavTree", headerNavTree);
        addChromeNavModel(model, sitePages, alternateLocaleUrls, activeLocale);
        model.addAttribute("navTitles", navTitles);
        model.addAttribute("chromeLabels", CmsChromeLabels.forLocale(activeLocale));
        model.addAttribute("brandUrl", brandUrl);
        model.addAttribute("site", site);
        model.addAttribute("siteCode", siteCode);
        model.addAttribute("pageBasePath", pageBasePath);
        model.addAttribute("pageTitle", title);
        model.addAttribute("pageDescription", excerpt);
        model.addAttribute("siteDescription", SiteThemeConfig.siteDescription(site, activeLocale));
        model.addAttribute("isDraft", isDraft);

        model.addAttribute("activeLocale", activeLocale);
        model.addAttribute("alternateLocaleUrls", alternateLocaleUrls);

        model.addAttribute("isPrivatePage", false);
        // La plantilla niega este valor: si falta, Thymeleaf corta la página a la mitad
        model.addAttribute("privateApp", false);
        model.addAttribute("isAuthenticated", isAuthenticated);
        model.addAttribute("canEdit", false);
        model.addAttribute("initialEditMode", false);
        model.addAttribute("availableContents", Collections.emptyList());
        model.addAttribute("currentLayoutJson", "{}");

        return new ModelAndView(VIEW_PAGE, model.asMap());
    }

    /**
     * Datos del chrome público (cabecera y pie): páginas según {@code config.navPlacement} y opciones del
     * selector de idioma con su nombre nativo («Español», «English», «中文»…).
     */
    static void addChromeNavModel(Model model, List<Page> sitePages, Map<String, String> alternateLocaleUrls, String activeLocale) {
        List<Page> pages = sitePages != null ? sitePages : List.of();
        model.addAttribute("headerPages", pages.stream().filter(Page::showInHeader).toList());
        model.addAttribute("footerPages", pages.stream().filter(Page::showInFooter).toList());

        String active = activeLocale != null && !activeLocale.isBlank() ? activeLocale : "es";
        java.util.Locale activeJl = java.util.Locale.forLanguageTag(active.replace('_', '-'));
        List<Map<String, Object>> options = new ArrayList<>();
        if (alternateLocaleUrls != null) {
            boolean anyExact = alternateLocaleUrls.keySet().stream().anyMatch(c -> c.equalsIgnoreCase(active));
            alternateLocaleUrls.forEach((code, url) -> {
                java.util.Locale jl = java.util.Locale.forLanguageTag(code.replace('_', '-'));
                String label = jl.getDisplayLanguage(jl);
                if (label == null || label.isBlank()) label = code;
                label = label.substring(0, 1).toUpperCase(jl) + label.substring(1);
                Map<String, Object> opt = new LinkedHashMap<>();
                opt.put("code", code);
                opt.put("label", label);
                opt.put("url", url);
                opt.put("active", anyExact ? code.equalsIgnoreCase(active)
                        : jl.getLanguage().equalsIgnoreCase(activeJl.getLanguage()));
                options.add(opt);
            });
        }
        model.addAttribute("localeOptions", options);
        model.addAttribute("activeLocaleShort", activeJl.getLanguage().isBlank() ? active : activeJl.getLanguage());
        String activeLabel = activeJl.getDisplayLanguage(activeJl);
        model.addAttribute("activeLocaleLabel", activeLabel == null || activeLabel.isBlank() ? active : activeLabel);
    }

    private ModelAndView notFound(Model model, String reason) {
        log.debug("Página no encontrada: {}", reason);
        ModelAndView mav = new ModelAndView(VIEW_NOT_FOUND);
        mav.setStatus(HttpStatus.NOT_FOUND);
        mav.addObject("pageTitle", "Página no encontrada");
        return mav;
    }
}
