package io.blocktics.apps.cms.web;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.cms.domain.CmsDisplayTemplate;
import io.blocktics.apps.cms.domain.CmsTemplate;
import io.blocktics.apps.cms.domain.Content;
import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.domain.VisibilityWindow;
import io.blocktics.apps.cms.dto.ContentDto;
import io.blocktics.apps.cms.dto.PageDto;
import io.blocktics.apps.cms.repository.PageTypeRepository;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.apps.cms.service.CmsDisplayTemplateService;
import io.blocktics.apps.cms.service.CmsNavigationMenuService;
import io.blocktics.apps.cms.service.CmsTemplateService;
import io.blocktics.apps.cms.service.ContentService;
import io.blocktics.apps.cms.service.ContentStructureService;
import io.blocktics.apps.cms.service.PageService;
import io.blocktics.apps.cms.widget.PageWidgetCatalog;
import io.blocktics.platform.api.ObjectDataAPI;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.SiteSummary;
import io.blocktics.platform.api.WorkflowDataAPI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Controller
@RequestMapping("/admin/cms")
@PreAuthorize("@access.can('cms:pages:read') or @access.can('cms:content:read')")
public class CmsAdminController {

    private static final Logger log = LoggerFactory.getLogger(CmsAdminController.class);

    private final PageService pageService;
    /** Días de anticipación con que el panel avisa que vuelve una temporada. */
    private static final int SEASON_NOTICE_DAYS = 30;

    private final ContentService contentService;
    private final SiteRepository siteRepository;
    private final PageTypeRepository pageTypeRepository;
    private final CmsTemplateService templateService;
    private final PageWidgetCatalog widgetCatalog;
    private final CmsDisplayTemplateService displayTemplateService;
    private final ContentStructureService structureService;
    private final PlatformAPI platformAPI;
    private final ObjectDataAPI objectDataAPI;
    private final WorkflowDataAPI workflowDataAPI;
    private final CmsNavigationMenuService navigationMenuService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public CmsAdminController(PageService pageService,
                               ContentService contentService,
                               SiteRepository siteRepository,
                               PageTypeRepository pageTypeRepository,
                               CmsTemplateService templateService,
                               PageWidgetCatalog widgetCatalog,
                               CmsDisplayTemplateService displayTemplateService,
                               ContentStructureService structureService,
                               PlatformAPI platformAPI) {
        this(pageService, contentService, siteRepository, pageTypeRepository, templateService,
             widgetCatalog, displayTemplateService, structureService, platformAPI, (ObjectDataAPI) null, null, null);
    }

    @Autowired
    public CmsAdminController(PageService pageService,
                               ContentService contentService,
                               SiteRepository siteRepository,
                               PageTypeRepository pageTypeRepository,
                               CmsTemplateService templateService,
                               PageWidgetCatalog widgetCatalog,
                               CmsDisplayTemplateService displayTemplateService,
                               ContentStructureService structureService,
                               PlatformAPI platformAPI,
                               ObjectProvider<ObjectDataAPI> objectDataAPIProvider,
                               ObjectProvider<WorkflowDataAPI> workflowDataAPIProvider,
                               ObjectProvider<CmsNavigationMenuService> navigationMenuServiceProvider) {
        this(pageService, contentService, siteRepository, pageTypeRepository, templateService,
             widgetCatalog, displayTemplateService, structureService, platformAPI,
             objectDataAPIProvider != null ? objectDataAPIProvider.getIfAvailable() : null,
             workflowDataAPIProvider != null ? workflowDataAPIProvider.getIfAvailable() : null,
             navigationMenuServiceProvider != null ? navigationMenuServiceProvider.getIfAvailable() : null);
    }

    public CmsAdminController(PageService pageService,
                               ContentService contentService,
                               SiteRepository siteRepository,
                               PageTypeRepository pageTypeRepository,
                               CmsTemplateService templateService,
                               PageWidgetCatalog widgetCatalog,
                               CmsDisplayTemplateService displayTemplateService,
                               ContentStructureService structureService,
                               PlatformAPI platformAPI,
                               ObjectDataAPI objectDataAPI) {
        this(pageService, contentService, siteRepository, pageTypeRepository, templateService,
             widgetCatalog, displayTemplateService, structureService, platformAPI, objectDataAPI, null, null);
    }

    public CmsAdminController(PageService pageService,
                               ContentService contentService,
                               SiteRepository siteRepository,
                               PageTypeRepository pageTypeRepository,
                               CmsTemplateService templateService,
                               PageWidgetCatalog widgetCatalog,
                               CmsDisplayTemplateService displayTemplateService,
                               ContentStructureService structureService,
                               PlatformAPI platformAPI,
                               ObjectDataAPI objectDataAPI,
                               WorkflowDataAPI workflowDataAPI,
                               CmsNavigationMenuService navigationMenuService) {
        this.pageService = pageService;
        this.contentService = contentService;
        this.siteRepository = siteRepository;
        this.pageTypeRepository = pageTypeRepository;
        this.templateService = templateService;
        this.widgetCatalog = widgetCatalog;
        this.displayTemplateService = displayTemplateService;
        this.structureService = structureService;
        this.platformAPI = platformAPI;
        this.objectDataAPI = objectDataAPI;
        this.workflowDataAPI = workflowDataAPI;
        this.navigationMenuService = navigationMenuService;
    }

    @PreAuthorize("@access.can('cms:pages:write')")
    @GetMapping(value = "/objects/catalog", produces = "application/json")
    @ResponseBody
    public ResponseEntity<List<ObjectDataAPI.ObjectSummary>> publishedObjectsCatalog() {
        if (objectDataAPI == null) {
            return ResponseEntity.ok(List.of());
        }
        return ResponseEntity.ok(objectDataAPI.listPublishedObjects());
    }

    private UUID resolveInstanceId() {
        return platformAPI.currentTenant().instanceId();
    }

    private List<io.blocktics.apps.cms.domain.PageType> resolvePageTypes() {
        UUID instanceId = resolveInstanceId();
        if (instanceId != null) {
            return pageTypeRepository.findAvailableForInstance(instanceId);
        }
        throw new IllegalStateException("No se pudo resolver el tenant autenticado");
    }

    private List<Site> resolveSites() {
        return siteRepository.findByInstanceId(resolveInstanceId());
    }

    private boolean isGlobalSession(UUID requestedSiteId, HttpSession session) {
        if (SiteSummary.GLOBAL_SCOPE_ID.equals(requestedSiteId)) {
            if (session != null) session.setAttribute("cms_active_site_id", SiteSummary.GLOBAL_SCOPE_ID);
            return true;
        }
        if (requestedSiteId == null && session != null) {
            Object raw = session.getAttribute("cms_active_site_id");
            return SiteSummary.GLOBAL_SCOPE_ID.equals(raw);
        }
        return false;
    }

    private Site resolveActiveSite(UUID requestedSiteId, HttpSession session) {
        if (isGlobalSession(requestedSiteId, session)) {
            return null;
        }
        List<Site> sites = resolveSites();
        if (sites.isEmpty()) return null;

        if (requestedSiteId != null) {
            Site match = sites.stream().filter(s -> s.getId().equals(requestedSiteId)).findFirst().orElse(null);
            if (match != null) {
                if (session != null) session.setAttribute("cms_active_site_id", match.getId());
                return match;
            }
        }

        if (session != null) {
            UUID sessionSiteId = (UUID) session.getAttribute("cms_active_site_id");
            if (sessionSiteId != null) {
                Site match = sites.stream().filter(s -> s.getId().equals(sessionSiteId)).findFirst().orElse(null);
                if (match != null) {
                    return match;
                }
            }
        }

        Site first = sites.get(0);
        if (session != null) session.setAttribute("cms_active_site_id", first.getId());
        return first;
    }

    public record PageTreeNode(PageDto page, int depth, int childrenCount) {}
    public record PageTemplateCard(CmsTemplate template, io.blocktics.apps.cms.dto.PageLayoutDto layout) {}

    // ── Pages (Site Builder estilo Liferay: Públicas, Privadas y Plantillas) ──

    @PreAuthorize("@access.can('cms:pages:read')")
    @GetMapping("/pages")
    public String pagesList(@RequestParam(required = false) UUID siteId,
                            @RequestParam(required = false) String tab,
                            HttpSession session,
                            Model model) {
        UUID instanceId = resolveInstanceId();
        List<Site> sites = resolveSites();
        boolean globalScope = isGlobalSession(siteId, session);
        Site activeSite = resolveActiveSite(siteId, session);

        List<PageDto> allPages;
        if (globalScope) {
            allPages = List.of();
        } else if (activeSite != null) {
            allPages = pageService.findBySite(activeSite.getId());
        } else {
            allPages = pageService.findByInstance(instanceId);
        }

        List<PageDto> publicPages = allPages.stream()
            .filter(p -> Boolean.TRUE.equals(p.getIsPublic()))
            .toList();
        List<PageDto> privatePages = allPages.stream()
            .filter(p -> !Boolean.TRUE.equals(p.getIsPublic()))
            .toList();

        List<CmsTemplate> pageTemplates = globalScope
            ? templateService.findGlobalByType(CmsTemplate.TemplateType.PAGE)
            : templateService.findForSiteIncludingGlobal(activeSite != null ? activeSite.getId() : null, CmsTemplate.TemplateType.PAGE);
        if (pageTemplates.isEmpty()) {
            templateService.seedDefaultTemplates();
            pageTemplates = globalScope
                ? templateService.findGlobalByType(CmsTemplate.TemplateType.PAGE)
                : templateService.findForSiteIncludingGlobal(activeSite != null ? activeSite.getId() : null, CmsTemplate.TemplateType.PAGE);
        }
        List<PageTemplateCard> pageTemplateCards = pageTemplates.stream()
            .map(t -> new PageTemplateCard(t, templateService.parsePageLayout(t.getContent())))
            .toList();

        String activeTab;
        if (globalScope) {
            activeTab = "templates";
        } else if ("private".equalsIgnoreCase(tab)) {
            activeTab = "private";
        } else if ("templates".equalsIgnoreCase(tab)) {
            activeTab = "templates";
        } else {
            activeTab = "public";
        }

        List<PageDto> currentTabPages = "private".equals(activeTab) ? privatePages : publicPages;
        List<PageTreeNode> pageTree = buildPageTree(currentTabPages);

        // Construir mapa siteId → siteCode para los links de visualización
        Map<UUID, String> siteCodeMap = new HashMap<>();
        for (Site s : sites) {
            siteCodeMap.put(s.getId(), s.getCode());
        }

        model.addAttribute("pages", currentTabPages);
        model.addAttribute("pageTree", pageTree);
        model.addAttribute("pageForest", buildPageForest(pageTree));
        model.addAttribute("pageTemplateCards", pageTemplateCards);
        model.addAttribute("pageTemplatesCount", pageTemplateCards.size());
        model.addAttribute("activeTab", activeTab);
        model.addAttribute("publicCount", publicPages.size());
        model.addAttribute("privateCount", privatePages.size());
        model.addAttribute("sites", sites);
        model.addAttribute("activeSite", activeSite);
        model.addAttribute("siteCodeMap", siteCodeMap);
        model.addAttribute("pageTitle", "Páginas");
        return "cms/pages/list";
    }

    @PreAuthorize("@access.can('cms:pages:write')")
    @GetMapping("/pages/new")
    public String newPageForm(@RequestParam(required = false) UUID siteId,
                              @RequestParam(required = false) UUID parentId,
                              @RequestParam(required = false, name = "public") Boolean publicParam,
                              HttpSession session,
                              Model model) {
        Site activeSite = resolveActiveSite(siteId, session);
        PageDto page = new PageDto();
        if (activeSite != null) {
            page.setSiteId(activeSite.getId());
        }

        boolean isPublic = publicParam != null ? publicParam : true;
        if (parentId != null) {
            Optional<PageDto> parentOpt = pageService.findById(parentId);
            if (parentOpt.isPresent()) {
                PageDto parent = parentOpt.get();
                page.setParentPageId(parent.getId());
                if (parent.getSiteId() != null) {
                    page.setSiteId(parent.getSiteId());
                }
                isPublic = Boolean.TRUE.equals(parent.getIsPublic());
            }
        }
        page.setIsPublic(isPublic);
        page.setOrderIndex(0);

        List<PageDto> parentCandidates = resolveParentCandidates(page.getSiteId(), isPublic, null);
        List<CmsTemplate> pageTemplates = templateService.findActiveForSiteIncludingGlobal(
            page.getSiteId(), CmsTemplate.TemplateType.PAGE);
        if (pageTemplates.isEmpty()) {
            templateService.seedDefaultTemplates();
            pageTemplates = templateService.findActiveForSiteIncludingGlobal(
                page.getSiteId(), CmsTemplate.TemplateType.PAGE);
        }

        model.addAttribute("page", page);
        model.addAttribute("sites", resolveSites());
        model.addAttribute("activeSite", activeSite);
        model.addAttribute("parentCandidates", parentCandidates);
        model.addAttribute("pageTemplates", pageTemplates);
        model.addAttribute("pageTypes", resolvePageTypes());
        model.addAttribute("statuses", Page.PageStatus.values());
        model.addAttribute("pageTitle", isPublic ? "Nueva página pública" : "Nueva página privada");
        model.addAttribute("formAction", "/admin/cms/pages");
        return "cms/pages/form";
    }

    @PreAuthorize("@access.can('cms:pages:write')")
    @PostMapping("/pages")
    public String createPage(@ModelAttribute PageDto dto, RedirectAttributes redirectAttrs) {
        String tab = Boolean.TRUE.equals(dto.getIsPublic()) ? "public" : "private";
        try {
            UUID instanceId = resolveInstanceId();
            dto.setInstanceId(instanceId);
            if (dto.getAuthorId() == null) dto.setAuthorId(platformAPI.currentUser().id());
            if (dto.getTemplateId() != null && (dto.getLayoutData() == null || dto.getLayoutData().isBlank())) {
                templateService.resolvePageTemplateLayout(dto.getTemplateId()).ifPresent(dto::setLayoutData);
            }
            pageService.create(dto);
            redirectAttrs.addFlashAttribute("successMessage", "Página creada correctamente.");
        } catch (Exception e) {
            log.error("Error creando página: {}", e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/cms/pages?tab=" + tab;
    }

    @PreAuthorize("@access.can('cms:pages:write')")
    @GetMapping("/pages/{id}/edit")
    public String editPageForm(@PathVariable UUID id, Model model) {
        return pageService.findById(id).map(page -> {
            List<Site> sites = resolveSites();
            Site activeSite = sites.stream()
                .filter(s -> s.getId().equals(page.getSiteId()))
                .findFirst().orElse(null);
            List<PageDto> parentCandidates = resolveParentCandidates(
                page.getSiteId(),
                Boolean.TRUE.equals(page.getIsPublic()),
                page.getId()
            );
            List<ContentDto> availableContents = (page.getSiteId() != null)
                ? contentService.findBySiteIncludingGlobal(page.getSiteId())
                : contentService.findGlobal();

            Map<UUID, ContentDto> contentById = new HashMap<>();
            for (ContentDto c : availableContents) {
                contentById.put(c.getId(), c);
            }
            List<ContentDto> assignedContents = new java.util.ArrayList<>();
            java.util.Set<UUID> seenAssigned = new java.util.HashSet<>();
            if (page.getLayoutData() != null && page.getLayoutData().trim().startsWith("{")) {
                io.blocktics.apps.cms.dto.PageLayoutDto parsedLayout = templateService.parsePageLayout(page.getLayoutData());
                if (parsedLayout != null) {
                    for (UUID cid : parsedLayout.collectAllContentIds()) {
                        ContentDto match = contentById.get(cid);
                        if (match != null && seenAssigned.add(cid)) {
                            assignedContents.add(match);
                        }
                    }
                }
            }

            model.addAttribute("page", page);
            model.addAttribute("sites", sites);
            model.addAttribute("activeSite", activeSite);
            model.addAttribute("parentCandidates", parentCandidates);
            model.addAttribute("availableContents", availableContents);
            model.addAttribute("assignedContents", assignedContents);
            model.addAttribute("pageTypes", resolvePageTypes());
            model.addAttribute("statuses", Page.PageStatus.values());
            model.addAttribute("pageTitle", "Configurar: " + page.getTitle());
            model.addAttribute("formAction", "/admin/cms/pages/" + id);
            return "cms/pages/form";
        }).orElse("redirect:/admin/cms/pages");
    }

    @PreAuthorize("@access.can('cms:pages:write')")
    @PostMapping("/pages/{id}")
    public String updatePage(@PathVariable UUID id, @ModelAttribute PageDto dto, RedirectAttributes redirectAttrs) {
        String tab = Boolean.TRUE.equals(dto.getIsPublic()) ? "public" : "private";
        try {
            pageService.update(id, dto);
            redirectAttrs.addFlashAttribute("successMessage", "Página actualizada correctamente.");
        } catch (Exception e) {
            log.error("Error actualizando página {}: {}", id, e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/cms/pages?tab=" + tab;
    }

    @PreAuthorize("@access.can('cms:pages:write')")
    @PostMapping("/pages/{id}/publish")
    public String publishPage(@PathVariable UUID id,
                              @RequestParam(required = false, defaultValue = "public") String tab,
                              RedirectAttributes redirectAttrs) {
        pageService.publish(id);
        redirectAttrs.addFlashAttribute("successMessage", "Página publicada.");
        return "redirect:/admin/cms/pages?tab=" + ("private".equalsIgnoreCase(tab) ? "private" : "public");
    }

    @PreAuthorize("@access.can('cms:pages:delete')")
    @PostMapping("/pages/{id}/delete")
    public String deletePage(@PathVariable UUID id,
                             @RequestParam(required = false, defaultValue = "public") String tab,
                             RedirectAttributes redirectAttrs) {
        pageService.delete(id);
        redirectAttrs.addFlashAttribute("successMessage", "Página eliminada.");
        return "redirect:/admin/cms/pages?tab=" + ("private".equalsIgnoreCase(tab) ? "private" : "public");
    }

    private List<PageDto> resolveParentCandidates(UUID siteId, boolean isPublic, UUID excludePageId) {
        if (siteId == null) return List.of();
        return pageService.findBySite(siteId).stream()
            .filter(p -> Boolean.TRUE.equals(p.getIsPublic()) == isPublic)
            .filter(p -> excludePageId == null || !excludePageId.equals(p.getId()))
            .toList();
    }

    private List<PageTreeNode> buildPageTree(List<PageDto> pages) {
        if (pages == null || pages.isEmpty()) return List.of();

        Map<UUID, PageDto> byId = new HashMap<>();
        for (PageDto p : pages) {
            byId.put(p.getId(), p);
        }

        Map<UUID, List<PageDto>> childrenMap = new HashMap<>();
        List<PageDto> roots = new java.util.ArrayList<>();
        for (PageDto p : pages) {
            UUID parentId = p.getParentPageId();
            if (parentId != null && byId.containsKey(parentId) && !parentId.equals(p.getId())) {
                childrenMap.computeIfAbsent(parentId, k -> new java.util.ArrayList<>()).add(p);
            } else {
                roots.add(p);
            }
        }

        java.util.Comparator<PageDto> comparator = java.util.Comparator
            .comparingInt((PageDto p) -> p.getOrderIndex() != null ? p.getOrderIndex() : 0)
            .thenComparing(p -> p.getTitle() != null ? p.getTitle() : "", String.CASE_INSENSITIVE_ORDER);
        roots.sort(comparator);
        childrenMap.values().forEach(list -> list.sort(comparator));

        List<PageTreeNode> result = new java.util.ArrayList<>();
        java.util.Set<UUID> visited = new java.util.HashSet<>();
        for (PageDto root : roots) {
            appendTreeNodes(root, 0, childrenMap, visited, result);
        }
        return result;
    }

    private void appendTreeNodes(PageDto current,
                                 int depth,
                                 Map<UUID, List<PageDto>> childrenMap,
                                 java.util.Set<UUID> visited,
                                 List<PageTreeNode> result) {
        if (!visited.add(current.getId())) return;
        List<PageDto> children = childrenMap.getOrDefault(current.getId(), List.of());
        result.add(new PageTreeNode(current, depth, children.size()));
        for (PageDto child : children) {
            appendTreeNodes(child, depth + 1, childrenMap, visited, result);
        }
    }

    /** Cuerpo de POST /pages/reorder: el sitio y la posición de cada página del árbol. */
    public record PageReorderRequest(UUID siteId, List<io.blocktics.apps.cms.service.PageService.TreePosition> items) {}

    @PreAuthorize("@access.can('cms:pages:write')")
    @PostMapping(value = "/pages/reorder", produces = "application/json")
    @ResponseBody
    public ResponseEntity<?> reorderPages(@RequestBody PageReorderRequest request) {
        UUID instanceId = resolveInstanceId();
        if (request == null || request.siteId() == null
                || siteRepository.findByIdAndInstanceId(request.siteId(), instanceId).isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "Sitio no válido"));
        }
        try {
            int changed = pageService.reorderTree(request.siteId(), request.items());
            return ResponseEntity.ok(Map.of("success", true, "changed", changed));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        }
    }

    /** Rama del árbol de páginas para la vista anidada (arrastrar y soltar). */
    public record PageBranch(PageDto page, List<PageBranch> children) {}

    private List<PageBranch> buildPageForest(List<PageTreeNode> flat) {
        List<PageBranch> roots = new java.util.ArrayList<>();
        java.util.Deque<PageBranch> stack = new java.util.ArrayDeque<>();
        java.util.Deque<Integer> depths = new java.util.ArrayDeque<>();
        for (PageTreeNode node : flat) {
            PageBranch branch = new PageBranch(node.page(), new java.util.ArrayList<>());
            while (!depths.isEmpty() && depths.peek() >= node.depth()) { depths.pop(); stack.pop(); }
            if (stack.isEmpty()) roots.add(branch); else stack.peek().children().add(branch);
            stack.push(branch); depths.push(node.depth());
        }
        return roots;
    }

    // ── Page Builder (Drag & Drop) ──────────────────────────────────────────

    @PreAuthorize("@access.can('cms:pages:write')")
    /**
     * El constructor separado se retiró (ADR-0056, fase 3): la página se diseña en un solo editor,
     * sobre la propia página ({@code ?edit=true}). Esta ruta queda para no romper enlaces guardados.
     */
    @GetMapping("/pages/{id}/builder")
    public String pageBuilder(@PathVariable UUID id) {
        UUID instanceId = resolveInstanceId();
        return pageService.findById(id).flatMap(page ->
                siteRepository.findByIdAndInstanceId(page.getSiteId(), instanceId).map(site ->
                    "redirect:" + (Boolean.TRUE.equals(page.getIsPublic()) ? "/public/" : "/private/")
                        + site.getCode() + "/" + page.getSlug() + "?edit=true"))
            .orElse("redirect:/admin/cms/pages");
    }

    @PreAuthorize("@access.can('cms:pages:write')")
    @PostMapping(value = "/pages/{id}/layout", produces = "application/json")
    @ResponseBody
    public ResponseEntity<?> savePageLayout(@PathVariable UUID id,
                                            @RequestBody(required = false) String jsonBody,
                                            @RequestParam(required = false) String layoutData) {
        try {
            String dataToSave = (jsonBody != null && !jsonBody.isBlank()) ? jsonBody : layoutData;
            if (dataToSave == null || dataToSave.isBlank()) {
                return ResponseEntity.badRequest().body(Map.of("success", false, "message", "Layout data es requerido"));
            }
            Optional<PageDto> updated = pageService.updateLayout(id, dataToSave);
            if (updated.isEmpty()) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("success", false, "message", "Página no encontrada o no pertenece al tenant actual"));
            }
            return ResponseEntity.ok(Map.of("success", true, "message", "Diseño guardado correctamente"));
        } catch (IllegalArgumentException e) {
            log.warn("Validación fallida guardando layout de página {}: {}", id, e.getMessage());
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        } catch (Exception e) {
            log.error("Error guardando layout de página {}: {}", id, e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    // ── Content ───────────────────────────────────────────────────────────────

    @PreAuthorize("@access.can('cms:content:read')")
    @GetMapping("/content")
    public String contentList(@RequestParam(required = false) UUID siteId,
                              HttpSession session,
                              Model model) {
        List<Site> sites = resolveSites();
        boolean globalScope = isGlobalSession(siteId, session);
        Site activeSite = resolveActiveSite(siteId, session);

        List<ContentDto> contents;
        if (globalScope) {
            contents = contentService.findGlobal();
        } else if (activeSite != null) {
            contents = contentService.findBySiteIncludingGlobal(activeSite.getId());
        } else {
            contents = contentService.findGlobal();
        }

        model.addAttribute("contents", contents);
        // Temporadas que vuelven pronto: sus precios y fechas son los del año anterior (RULE-CONTENT-007)
        LocalDate today = VisibilityWindow.today();
        model.addAttribute("returningSoon", contents.stream()
            .filter(c -> c.getStatus() == Content.ContentStatus.PUBLISHED
                && c.visibilityWindow().returnsWithin(today, SEASON_NOTICE_DAYS))
            .toList());
        model.addAttribute("sites", sites);
        model.addAttribute("activeSite", activeSite);
        model.addAttribute("pageTitle", globalScope ? "Contenido Global" : "Contenido");
        return "cms/content/list";
    }

    @PreAuthorize("@access.can('cms:content:write')")
    @GetMapping("/content/new")
    public String newContentForm(@RequestParam(required = false) UUID siteId,
                                 HttpSession session,
                                 Model model) {
        boolean globalScope = isGlobalSession(siteId, session);
        Site activeSite = resolveActiveSite(siteId, session);
        ContentDto content = new ContentDto();
        if (!globalScope && activeSite != null) {
            content.setSiteId(activeSite.getId());
        }
        ContentStructureService.DefaultStructurePair defaultPair = structureService.ensureDefaultStructureAndTemplate();
        content.setStructureId(defaultPair.structure().getId());
        content.setTemplateId(defaultPair.template().getId());

        List<PageDto> sitePages = (!globalScope && activeSite != null)
            ? pageService.findBySite(activeSite.getId())
            : List.of();

        model.addAttribute("content", content);
        model.addAttribute("sites", resolveSites());
        model.addAttribute("activeSite", activeSite);
        model.addAttribute("pages", sitePages);
        model.addAttribute("structures", structureService.findActiveForSite(content.getSiteId()));
        model.addAttribute("initialDataJson", "{}");
        model.addAttribute("isEdit", false);
        model.addAttribute("statuses", Content.ContentStatus.values());
        model.addAttribute("pageTitle", globalScope ? "Nuevo contenido global" : "Nuevo contenido");
        model.addAttribute("formAction", "/admin/cms/content");
        return "cms/content/form";
    }

    @PreAuthorize("@access.can('cms:content:write')")
    @PostMapping("/content")
    public String createContent(@ModelAttribute ContentDto dto, RedirectAttributes redirectAttrs) {
        try {
            if (dto.getStructureId() == null) {
                redirectAttrs.addFlashAttribute("errorMessage", "Debes seleccionar una Estructura de Contenido.");
                return "redirect:/admin/cms/content/new";
            }
            if (dto.getTemplateId() == null) {
                redirectAttrs.addFlashAttribute("errorMessage", "Debes seleccionar una Plantilla de visualización asociada a la estructura.");
                return "redirect:/admin/cms/content/new";
            }
            UUID instanceId = resolveInstanceId();
            dto.setInstanceId(instanceId);
            if (dto.getAuthorId() == null) dto.setAuthorId(platformAPI.currentUser().id());
            contentService.create(dto);
            redirectAttrs.addFlashAttribute("successMessage", "Contenido creado correctamente.");
        } catch (Exception e) {
            log.error("Error creando contenido: {}", e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/cms/content/new";
        }
        return "redirect:/admin/cms/content";
    }

    @PreAuthorize("@access.can('cms:content:write')")
    @GetMapping("/content/{id}/edit")
    public String editContentForm(@PathVariable UUID id, Model model) {
        UUID instanceId = resolveInstanceId();
        return contentService.findById(id).map(content -> {
            List<PageDto> sitePages = (content.getSiteId() != null)
                ? pageService.findBySite(content.getSiteId())
                : pageService.findByInstance(instanceId);
            if (content.getStructureId() == null) {
                ContentStructureService.DefaultStructurePair defaultPair = structureService.ensureDefaultStructureAndTemplate();
                content.setStructureId(defaultPair.structure().getId());
                content.setTemplateId(defaultPair.template().getId());
                if (content.getData() == null || content.getData().isEmpty()) {
                    Map<String, Object> migrated = new java.util.LinkedHashMap<>();
                    migrated.put("titulo", content.getTitle() != null ? content.getTitle() : "");
                    migrated.put("descripcion", content.getExcerpt() != null ? content.getExcerpt() : "");
                    migrated.put("contenido_html", content.getBody() != null ? content.getBody() : "");
                    content.setData(migrated);
                }
            }
            String initialDataJson = content.getData() != null ? structureService.toJson(content.getData()) : "{}";
            model.addAttribute("content", content);
            model.addAttribute("sites", resolveSites());
            model.addAttribute("pages", sitePages);
            model.addAttribute("structures", structureService.findActiveForSite(content.getSiteId()));
            model.addAttribute("initialDataJson", initialDataJson);
            model.addAttribute("isEdit", true);
            model.addAttribute("statuses", Content.ContentStatus.values());
            model.addAttribute("pageTitle", "Editar: " + content.getTitle());
            model.addAttribute("formAction", "/admin/cms/content/" + id);
            return "cms/content/form";
        }).orElse("redirect:/admin/cms/content");
    }

    @PreAuthorize("@access.can('cms:content:write')")
    @PostMapping("/content/{id}")
    public String updateContent(@PathVariable UUID id, @ModelAttribute ContentDto dto, RedirectAttributes redirectAttrs) {
        try {
            if (dto.getStructureId() == null || dto.getTemplateId() == null) {
                redirectAttrs.addFlashAttribute("errorMessage", "Todo contenido debe tener una Estructura y una Plantilla asociada.");
                return "redirect:/admin/cms/content/" + id + "/edit";
            }
            contentService.update(id, dto);
            redirectAttrs.addFlashAttribute("successMessage", "Contenido actualizado correctamente.");
        } catch (Exception e) {
            log.error("Error actualizando contenido {}: {}", id, e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/cms/content/" + id + "/edit";
        }
        return "redirect:/admin/cms/content";
    }

    @PreAuthorize("@access.can('cms:content:publish')")
    @PostMapping("/content/{id}/publish")
    public String publishContent(@PathVariable UUID id, RedirectAttributes redirectAttrs) {
        try {
            contentService.publish(id);
            redirectAttrs.addFlashAttribute("successMessage", "Contenido publicado correctamente.");
        } catch (Exception e) {
            log.error("Error publicando contenido {}: {}", id, e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/cms/content";
    }

    @PreAuthorize("@access.can('cms:content:delete')")
    @PostMapping("/content/{id}/delete")
    public String deleteContent(@PathVariable UUID id, RedirectAttributes redirectAttrs) {
        try {
            contentService.delete(id);
            redirectAttrs.addFlashAttribute("successMessage", "Contenido eliminado.");
        } catch (Exception e) {
            log.error("Error eliminando contenido {}: {}", id, e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/cms/content";
    }
}
