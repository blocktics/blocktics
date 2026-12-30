package io.blocktics.apps.cms.web;

import io.blocktics.apps.cms.domain.CmsTemplate;
import io.blocktics.apps.cms.service.CmsTemplateService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.UUID;

/**
 * Alta, edición y borrado de plantillas de sitio. El listado está en /admin/cms/sites?tab=templates.
 */
@Controller
@RequestMapping("/admin/cms/templates")
@PreAuthorize("@access.can('cms:templates:read')")
public class CmsTemplateAdminController {

    private static final String LIST = "redirect:/admin/cms/sites?tab=templates";

    private static final Logger log = LoggerFactory.getLogger(CmsTemplateAdminController.class);

    private final CmsTemplateService templateService;

    public CmsTemplateAdminController(CmsTemplateService templateService) {
        this.templateService = templateService;
    }

    @GetMapping
    public String listRedirect() {
        return LIST;
    }

    @PreAuthorize("@access.can('cms:page-templates:write')")
    @PostMapping("/seed")
    public String seedDefaults(RedirectAttributes ra) {
        int created = templateService.seedDefaultTemplates();
        if (created > 0) {
            ra.addFlashAttribute("successMessage", "Se cargaron " + created + " plantillas base en esta instancia.");
        } else {
            ra.addFlashAttribute("successMessage", "Todas las plantillas base ya están disponibles.");
        }
        return LIST;
    }

    @PreAuthorize("@access.can('cms:page-templates:write')")
    @GetMapping("/new")
    public String newForm(Model model) {
        CmsTemplate template = new CmsTemplate();
        template.setIsActive(true);
        template.setContent(templateService.defaultJsonSkeleton());
        populateFormModel(template, "/admin/cms/templates", "Nueva plantilla de sitio", model);
        return "cms/templates/form";
    }

    @PreAuthorize("@access.can('cms:page-templates:write')")
    @PostMapping
    public String create(@ModelAttribute CmsTemplate template, RedirectAttributes ra) {
        try {
            templateService.create(template);
            ra.addFlashAttribute("successMessage", "Plantilla creada correctamente.");
            return LIST;
        } catch (Exception e) {
            log.warn("Error creando plantilla: {}", e.getMessage());
            ra.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/cms/templates/new";
        }
    }

    @PreAuthorize("@access.can('cms:page-templates:write')")
    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable UUID id, Model model) {
        return templateService.findById(id).map(template -> {
            populateFormModel(template, "/admin/cms/templates/" + id, "Editar plantilla: " + template.getName(), model);
            return "cms/templates/form";
        }).orElse(LIST);
    }

    @PreAuthorize("@access.can('cms:page-templates:write')")
    @PostMapping("/{id}")
    public String update(@PathVariable UUID id, @ModelAttribute CmsTemplate updated, RedirectAttributes ra) {
        try {
            templateService.update(id, updated);
            ra.addFlashAttribute("successMessage", "Plantilla actualizada.");
            return LIST;
        } catch (Exception e) {
            log.warn("Error actualizando plantilla {}: {}", id, e.getMessage());
            ra.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/cms/templates/" + id + "/edit";
        }
    }

    @PreAuthorize("@access.can('cms:page-templates:write')")
    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes ra) {
        templateService.delete(id);
        ra.addFlashAttribute("successMessage", "Plantilla eliminada.");
        return LIST;
    }

    private void populateFormModel(CmsTemplate template, String formAction, String pageTitle, Model model) {
        model.addAttribute("template", template);
        // Pasa por SiteTemplateSpec para que el editor reciba el formato actual también en plantillas antiguas
        model.addAttribute("templateContent", templateService.normalizeJson(template.getContent()));
        model.addAttribute("formAction", formAction);
        model.addAttribute("pageTitle", pageTitle);
    }
}
