package io.blocktics.apps.cms.web;

import io.blocktics.apps.cms.domain.ContentStructure;
import io.blocktics.apps.cms.domain.ContentTemplate;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.repository.SiteRepository;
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

/**
 * CRUD administrativo de Estructuras de Contenido Web (pestaña Estructuras en Contenido).
 * Soporta ámbito Global (compartido por referencia directa en todos los sitios) y ámbito de Sitio.
 */
@Controller
@RequestMapping("/admin/cms/structures")
@PreAuthorize("@access.can('cms:structures:read')")
public class CmsStructureAdminController {

    private final ContentStructureService structureService;
    private final ContentTemplateService templateService;
    private final SiteRepository siteRepository;
    private final PlatformAPI platformAPI;

    public CmsStructureAdminController(ContentStructureService structureService,
                                       ContentTemplateService templateService,
                                       SiteRepository siteRepository,
                                       PlatformAPI platformAPI) {
        this.structureService = structureService;
        this.templateService = templateService;
        this.siteRepository = siteRepository;
        this.platformAPI = platformAPI;
    }

    @GetMapping
    public String list(HttpSession session, Model model) {
        boolean globalScope = isGlobalSession(session);
        Site activeSite = globalScope ? null : resolveActiveSite(session);
        UUID activeSiteId = activeSite != null ? activeSite.getId() : null;

        List<ContentStructure> structures = structureService.findForScope(activeSiteId, globalScope);
        model.addAttribute("structures", structures);
        model.addAttribute("templateCounts", structureService.countTemplatesByStructure(structures));
        model.addAttribute("contentCounts", structureService.countContentsByStructure(structures));
        model.addAttribute("activeSite", activeSite);
        model.addAttribute("isGlobalScope", globalScope || activeSite == null);
        model.addAttribute("pageTitle", (globalScope || activeSite == null) ? "Estructuras Globales" : "Estructuras");
        return "cms/structures/list";
    }

    @PreAuthorize("@access.can('cms:structures:write')")
    @GetMapping("/new")
    public String newForm(HttpSession session, Model model) {
        boolean globalScope = isGlobalSession(session);
        Site activeSite = globalScope ? null : resolveActiveSite(session);

        ContentStructure structure = new ContentStructure();
        structure.setIsActive(true);
        if (!globalScope && activeSite != null) {
            structure.setSiteId(activeSite.getId());
        }
        populateFormModel(model, structure, "[]", false);
        return "cms/structures/form";
    }

    @PreAuthorize("@access.can('cms:structures:write')")
    @PostMapping
    public String create(@ModelAttribute("structure") ContentStructure form,
                         @RequestParam("fieldsJson") String fieldsJson,
                         RedirectAttributes redirectAttrs) {
        try {
            structureService.create(form, fieldsJson);
            redirectAttrs.addFlashAttribute("successMessage", "Estructura de contenido creada correctamente.");
            return "redirect:/admin/cms/structures";
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/cms/structures/new";
        }
    }

    @PreAuthorize("@access.can('cms:structures:write')")
    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable UUID id, Model model) {
        return structureService.findById(id).map(structure -> {
            String fieldsJson = structureService.toJson(structure.getFields());
            populateFormModel(model, structure, fieldsJson, true);
            return "cms/structures/form";
        }).orElse("redirect:/admin/cms/structures");
    }

    @PreAuthorize("@access.can('cms:structures:write')")
    @PostMapping("/{id}")
    public String update(@PathVariable UUID id,
                         @ModelAttribute("structure") ContentStructure form,
                         @RequestParam("fieldsJson") String fieldsJson,
                         RedirectAttributes redirectAttrs) {
        try {
            structureService.update(id, form, fieldsJson);
            redirectAttrs.addFlashAttribute("successMessage", "Estructura de contenido actualizada correctamente.");
            return "redirect:/admin/cms/structures";
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/cms/structures/" + id + "/edit";
        }
    }

    @PreAuthorize("@access.can('cms:structures:delete')")
    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirectAttrs) {
        try {
            structureService.delete(id);
            redirectAttrs.addFlashAttribute("successMessage", "Estructura eliminada.");
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/cms/structures";
    }

    /**
     * Endpoint JSON consumido por el editor de Plantillas de Contenido y el formulario dinámico de Contenidos
     * para obtener los campos de la estructura y sus plantillas activas asociadas (propias del sitio + globales).
     */
    @GetMapping(value = "/{id}/schema", produces = "application/json")
    @ResponseBody
    public ResponseEntity<?> getSchema(@PathVariable UUID id,
                                       @RequestParam(required = false) UUID siteId) {
        return structureService.findById(id).map(structure -> {
            List<ContentTemplate> templates = templateService.findActiveByStructure(id, siteId);
            List<Map<String, Object>> templateSummaries = templates.stream().map(t -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", t.getId().toString());
                m.put("name", t.getName() + (t.getSiteId() == null ? " (Global)" : ""));
                m.put("code", t.getCode());
                m.put("isGlobal", t.getSiteId() == null);
                m.put("isDefault", Boolean.TRUE.equals(t.getIsDefault()));
                return m;
            }).toList();

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("id", structure.getId().toString());
            payload.put("name", structure.getName());
            payload.put("code", structure.getCode());
            payload.put("isGlobal", structure.getSiteId() == null);
            payload.put("fields", structure.getFields());
            payload.put("starterTemplate", structureService.generateStarterTemplate(structure));
            payload.put("templates", templateSummaries);
            return ResponseEntity.ok(payload);
        }).orElseGet(() -> ResponseEntity.notFound().build());
    }

    private void populateFormModel(Model model, ContentStructure structure, String fieldsJson, boolean isEdit) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        model.addAttribute("structure", structure);
        model.addAttribute("fieldsJson", fieldsJson);
        model.addAttribute("sites", siteRepository.findByInstanceId(instanceId));
        model.addAttribute("isEdit", isEdit);
        model.addAttribute("pageTitle", isEdit ? "Editar Estructura: " + structure.getName() : "Nueva Estructura de Contenido");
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
