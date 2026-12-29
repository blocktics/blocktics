package io.blocktics.apps.cms.web;

import io.blocktics.apps.cms.domain.CmsTemplate;
import io.blocktics.apps.cms.service.CmsTemplateService;
import io.blocktics.platform.api.SiteSummary;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.UUID;

/**
 * Controlador CRUD para Plantillas de Página y Plantillas de Sitio.
 * Las vistas de listado viven directamente en sus pestañas naturales:
 * - Plantillas de Sitio  → /admin/cms/sites?tab=templates
 * - Plantillas de Página → /admin/cms/pages?tab=templates
 */
@Controller
@RequestMapping("/admin/cms/templates")
@PreAuthorize("@access.can('cms:templates:read')")
public class CmsTemplateAdminController {

    private static final Logger log = LoggerFactory.getLogger(CmsTemplateAdminController.class);

    private final CmsTemplateService templateService;

    public CmsTemplateAdminController(CmsTemplateService templateService) {
        this.templateService = templateService;
    }

    @GetMapping
    public String listRedirect(@RequestParam(required = false, defaultValue = "page") String tab) {
        return "site".equalsIgnoreCase(tab)
            ? "redirect:/admin/cms/sites?tab=templates"
            : "redirect:/admin/cms/pages?tab=templates";
    }

    @PreAuthorize("@access.can('cms:page-templates:write')")
    @PostMapping("/seed")
    public String seedDefaults(@RequestParam(required = false, defaultValue = "page") String tab,
                               RedirectAttributes ra) {
        int created = templateService.seedDefaultTemplates();
        if (created > 0) {
            ra.addFlashAttribute("successMessage", "Se cargaron " + created + " plantillas base en esta instancia.");
        } else {
            ra.addFlashAttribute("successMessage", "Todas las plantillas base ya están disponibles.");
        }
        return returnUrlFor(tab);
    }

    @PreAuthorize("@access.can('cms:page-templates:write')")
    @GetMapping("/new")
    public String newForm(@RequestParam(required = false, defaultValue = "PAGE") String type,
                          HttpSession session,
                          Model model) {
        CmsTemplate.TemplateType templateType = "SITE".equalsIgnoreCase(type)
            ? CmsTemplate.TemplateType.SITE
            : CmsTemplate.TemplateType.PAGE;

        CmsTemplate template = new CmsTemplate();
        template.setType(templateType);
        template.setIsActive(true);
        template.setContent(templateService.defaultJsonSkeleton(templateType));

        // Si se crea una Plantilla de Página estando dentro de un sitio concreto, se asocia a ese sitio.
        // Si se crea desde el Ámbito Global (o es Plantilla de Sitio), siteId queda null (Global).
        if (templateType == CmsTemplate.TemplateType.PAGE && session != null) {
            Object rawSiteId = session.getAttribute("cms_active_site_id");
            if (rawSiteId instanceof UUID activeSiteId && !SiteSummary.GLOBAL_SCOPE_ID.equals(activeSiteId)) {
                template.setSiteId(activeSiteId);
            }
        }

        populateFormModel(template, "/admin/cms/templates",
            templateType == CmsTemplate.TemplateType.SITE ? "Nueva plantilla de sitio" : "Nueva plantilla de página",
            model);
        return "cms/templates/form";
    }

    @PreAuthorize("@access.can('cms:page-templates:write')")
    @PostMapping
    public String create(@ModelAttribute CmsTemplate template, RedirectAttributes ra) {
        String tab = template.getType() == CmsTemplate.TemplateType.SITE ? "site" : "page";
        try {
            templateService.create(template);
            ra.addFlashAttribute("successMessage", "Plantilla creada correctamente.");
            return returnUrlFor(tab);
        } catch (Exception e) {
            log.warn("Error creando plantilla: {}", e.getMessage());
            ra.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/cms/templates/new?type=" + (template.getType() != null ? template.getType().name() : "PAGE");
        }
    }

    @PreAuthorize("@access.can('cms:page-templates:write')")
    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable UUID id, Model model) {
        return templateService.findById(id).map(template -> {
            populateFormModel(template, "/admin/cms/templates/" + id, "Editar plantilla: " + template.getName(), model);
            return "cms/templates/form";
        }).orElse("redirect:/admin/cms/pages?tab=templates");
    }

    @PreAuthorize("@access.can('cms:page-templates:write')")
    @PostMapping("/{id}")
    public String update(@PathVariable UUID id, @ModelAttribute CmsTemplate updated, RedirectAttributes ra) {
        String tab = updated.getType() == CmsTemplate.TemplateType.SITE ? "site" : "page";
        try {
            templateService.update(id, updated);
            ra.addFlashAttribute("successMessage", "Plantilla actualizada.");
            return returnUrlFor(tab);
        } catch (Exception e) {
            log.warn("Error actualizando plantilla {}: {}", id, e.getMessage());
            ra.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/cms/templates/" + id + "/edit";
        }
    }

    @PreAuthorize("@access.can('cms:page-templates:write')")
    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id,
                         @RequestParam(required = false, defaultValue = "page") String tab,
                         RedirectAttributes ra) {
        templateService.delete(id);
        ra.addFlashAttribute("successMessage", "Plantilla eliminada.");
        return returnUrlFor(tab);
    }

    private void populateFormModel(CmsTemplate template, String formAction, String pageTitle, Model model) {
        List<CmsTemplate> availablePageTemplates = templateService.findActiveByType(CmsTemplate.TemplateType.PAGE);
        if (availablePageTemplates.isEmpty()) {
            templateService.seedDefaultTemplates();
            availablePageTemplates = templateService.findActiveByType(CmsTemplate.TemplateType.PAGE);
        }
        model.addAttribute("template", template);
        model.addAttribute("availablePageTemplates", availablePageTemplates);
        model.addAttribute("backUrl", template.getType() == CmsTemplate.TemplateType.SITE
            ? "/admin/cms/sites?tab=templates" : "/admin/cms/pages?tab=templates");
        model.addAttribute("formAction", formAction);
        model.addAttribute("pageTitle", pageTitle);
    }

    private String returnUrlFor(String tab) {
        return "site".equalsIgnoreCase(tab)
            ? "redirect:/admin/cms/sites?tab=templates"
            : "redirect:/admin/cms/pages?tab=templates";
    }
}
