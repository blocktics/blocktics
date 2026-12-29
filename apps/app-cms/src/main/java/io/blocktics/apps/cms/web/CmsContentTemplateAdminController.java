package io.blocktics.apps.cms.web;

import io.blocktics.apps.cms.domain.ContentStructure;
import io.blocktics.apps.cms.domain.ContentTemplate;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.apps.cms.service.ContentRenderService;
import io.blocktics.apps.cms.service.ContentStructureService;
import io.blocktics.apps.cms.service.ContentTemplateService;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.SiteSummary;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.*;
import java.util.stream.Collectors;

/**
 * CRUD administrativo de Plantillas de Visualización de Contenidos Web (pestaña Plantillas en Contenido).
 * Soporta ámbito Global y de Sitio, apuntando directamente a estructuras globales o del mismo sitio sin copiar.
 */
@Controller
@RequestMapping("/admin/cms/content-templates")
@PreAuthorize("@access.can('cms:templates:read')")
public class CmsContentTemplateAdminController {

    private final ContentTemplateService templateService;
    private final ContentStructureService structureService;
    private final ContentRenderService renderService;
    private final SiteRepository siteRepository;
    private final PlatformAPI platformAPI;

    public CmsContentTemplateAdminController(ContentTemplateService templateService,
                                             ContentStructureService structureService,
                                             ContentRenderService renderService,
                                             SiteRepository siteRepository,
                                             PlatformAPI platformAPI) {
        this.templateService = templateService;
        this.structureService = structureService;
        this.renderService = renderService;
        this.siteRepository = siteRepository;
        this.platformAPI = platformAPI;
    }

    @GetMapping
    public String list(@RequestParam(required = false) UUID structureId,
                       HttpSession session,
                       Model model) {
        boolean globalScope = isGlobalSession(session);
        Site activeSite = globalScope ? null : resolveActiveSite(session);
        UUID activeSiteId = activeSite != null ? activeSite.getId() : null;

        List<ContentStructure> structures = structureService.findForScope(activeSiteId, globalScope);
        Map<UUID, ContentStructure> structureMap = structureService.findAll().stream()
            .collect(Collectors.toMap(ContentStructure::getId, s -> s));

        model.addAttribute("templates", templateService.findForScope(activeSiteId, globalScope, structureId));
        model.addAttribute("structures", structures);
        model.addAttribute("structureMap", structureMap);
        model.addAttribute("selectedStructureId", structureId);
        model.addAttribute("activeSite", activeSite);
        model.addAttribute("isGlobalScope", globalScope || activeSite == null);
        model.addAttribute("pageTitle", (globalScope || activeSite == null) ? "Plantillas Globales" : "Plantillas");
        return "cms/content-templates/list";
    }

    @PreAuthorize("@access.can('cms:templates:write')")
    @GetMapping("/new")
    public String newForm(@RequestParam(required = false) UUID structureId,
                          HttpSession session,
                          Model model,
                          RedirectAttributes redirectAttrs) {
        boolean globalScope = isGlobalSession(session);
        Site activeSite = globalScope ? null : resolveActiveSite(session);
        UUID activeSiteId = (!globalScope && activeSite != null) ? activeSite.getId() : null;

        List<ContentStructure> structures = structureService.findActiveForSite(activeSiteId);
        if (structures.isEmpty()) {
            redirectAttrs.addFlashAttribute("errorMessage",
                "Primero debes crear al menos una Estructura de Contenido en este ámbito (o Global) antes de crear una plantilla.");
            return "redirect:/admin/cms/structures/new";
        }

        ContentStructure selected = structureId != null
            ? structures.stream().filter(s -> s.getId().equals(structureId)).findFirst().orElse(structures.get(0))
            : structures.get(0);

        ContentTemplate template = new ContentTemplate();
        template.setStructureId(selected.getId());
        template.setSiteId(activeSiteId);
        template.setName(selected.getName() + " — Plantilla");
        template.setTemplateBody(structureService.generateStarterTemplate(selected));
        template.setIsActive(true);

        populateFormModel(model, template, structures, false);
        return "cms/content-templates/form";
    }

    @PreAuthorize("@access.can('cms:templates:write')")
    @PostMapping
    public String create(@ModelAttribute("template") ContentTemplate form,
                         RedirectAttributes redirectAttrs) {
        try {
            templateService.create(form);
            redirectAttrs.addFlashAttribute("successMessage", "Plantilla de contenido creada correctamente.");
            return "redirect:/admin/cms/content-templates" + (form.getStructureId() != null ? "?structureId=" + form.getStructureId() : "");
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/cms/content-templates/new" + (form.getStructureId() != null ? "?structureId=" + form.getStructureId() : "");
        }
    }

    @PreAuthorize("@access.can('cms:templates:write')")
    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable UUID id, Model model) {
        return templateService.findById(id).map(template -> {
            List<ContentStructure> structures = structureService.findForScope(template.getSiteId(), template.getSiteId() == null);
            populateFormModel(model, template, structures, true);
            return "cms/content-templates/form";
        }).orElse("redirect:/admin/cms/content-templates");
    }

    @PreAuthorize("@access.can('cms:templates:write')")
    @PostMapping("/{id}")
    public String update(@PathVariable UUID id,
                         @ModelAttribute("template") ContentTemplate form,
                         RedirectAttributes redirectAttrs) {
        try {
            templateService.update(id, form);
            redirectAttrs.addFlashAttribute("successMessage", "Plantilla de contenido actualizada correctamente.");
            return "redirect:/admin/cms/content-templates" + (form.getStructureId() != null ? "?structureId=" + form.getStructureId() : "");
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/cms/content-templates/" + id + "/edit";
        }
    }

    /**
     * Vuelve a escribir el cuerpo de las plantillas integradas (Hero, Bento, Planes, etc.) con la versión
     * de esta versión de BlockTics. Solo toca las plantillas por defecto cuyo código es el integrado;
     * las plantillas propias del sitio no cambian.
     */
    @PreAuthorize("@access.can('cms:templates:delete')")
    @PostMapping("/refresh-built-in")
    public String refreshBuiltIn(RedirectAttributes redirectAttrs) {
        try {
            int n = structureService.ensureBuiltInStructuresAndTemplates(platformAPI.currentTenant().instanceId(), true).size();
            redirectAttrs.addFlashAttribute("successMessage",
                "Plantillas integradas actualizadas (" + n + " estructuras revisadas). Las plantillas propias no se tocaron.");
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", "No se pudieron actualizar las plantillas integradas: " + e.getMessage());
        }
        return "redirect:/admin/cms/content-templates";
    }

    @PreAuthorize("@access.can('cms:templates:delete')")
    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirectAttrs) {
        try {
            templateService.delete(id);
            redirectAttrs.addFlashAttribute("successMessage", "Plantilla de contenido eliminada.");
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/cms/content-templates";
    }

    @PreAuthorize("@access.can('cms:templates:write')")
    @PostMapping(value = "/preview", produces = "application/json")
    @ResponseBody
    public ResponseEntity<?> preview(@RequestBody Map<String, String> payload) {
        String structureIdRaw = payload.get("structureId");
        String templateBody = payload.getOrDefault("templateBody", "");
        if (structureIdRaw == null || structureIdRaw.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "structureId es requerido"));
        }
        try {
            UUID structureId = UUID.fromString(structureIdRaw);
            Optional<ContentStructure> structureOpt = structureService.findById(structureId);
            if (structureOpt.isEmpty()) {
                return ResponseEntity.notFound().build();
            }
            String html = renderService.renderPreview(structureOpt.get(), templateBody);
            return ResponseEntity.ok(Map.of("html", html));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    private void populateFormModel(Model model,
                                   ContentTemplate template,
                                   List<ContentStructure> structures,
                                   boolean isEdit) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        model.addAttribute("template", template);
        model.addAttribute("structures", structures);
        model.addAttribute("sites", siteRepository.findByInstanceId(instanceId));
        model.addAttribute("isEdit", isEdit);
        model.addAttribute("pageTitle", isEdit ? "Editar Plantilla: " + template.getName() : "Nueva Plantilla de Contenido");
    }

    private boolean isGlobalSession(HttpSession session) {
        if (session == null) return false;
        return SiteSummary.GLOBAL_SCOPE_ID.equals(session.getAttribute("cms_active_site_id"));
    }

    private Site resolveActiveSite(HttpSession session) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        List<Site> sites = siteRepository.findByInstanceId(instanceId);
        if (sites.isEmpty()) return null;
        if (session != null) {
            Object raw = session.getAttribute("cms_active_site_id");
            if (raw instanceof UUID sessionSiteId) {
                return sites.stream().filter(s -> s.getId().equals(sessionSiteId)).findFirst().orElse(sites.get(0));
            }
        }
        return sites.get(0);
    }
}
