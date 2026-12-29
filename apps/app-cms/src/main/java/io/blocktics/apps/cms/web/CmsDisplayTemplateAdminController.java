package io.blocktics.apps.cms.web;

import io.blocktics.apps.cms.domain.CmsDisplayTemplate;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.apps.cms.service.CmsDisplayTemplateService;
import io.blocktics.apps.cms.widget.PageWidgetCatalog;
import io.blocktics.platform.widget.PageWidgetDefinition;
import io.blocktics.platform.api.PlatformAPI;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.UUID;

/**
 * CRUD administrativo de Plantillas de Visualización (ADT — Application Display Templates)
 * para personalizar el HTML, estilos Tailwind y comportamiento Alpine.js de los widgets CMS.
 */
@Controller
@RequestMapping("/admin/cms/display-templates")
@PreAuthorize("@access.can('cms:templates:read')")
public class CmsDisplayTemplateAdminController {

    private final CmsDisplayTemplateService service;
    private final PageWidgetCatalog widgetCatalog;
    private final SiteRepository siteRepository;
    private final PlatformAPI platformAPI;

    public CmsDisplayTemplateAdminController(CmsDisplayTemplateService service,
                                             PageWidgetCatalog widgetCatalog,
                                             SiteRepository siteRepository,
                                             PlatformAPI platformAPI) {
        this.service = service;
        this.widgetCatalog = widgetCatalog;
        this.siteRepository = siteRepository;
        this.platformAPI = platformAPI;
    }

    @GetMapping
    public String list(@RequestParam(required = false) String widgetCode, Model model) {
        model.addAttribute("templates", service.findAll(widgetCode));
        model.addAttribute("widgets", widgetCatalog.findAll());
        model.addAttribute("widgetsByCategory", widgetCatalog.findAllGroupedByCategory());
        model.addAttribute("selectedWidget", widgetCode != null ? widgetCode : "");
        model.addAttribute("pageTitle", "Plantillas de visualización");
        return "cms/display-templates/list";
    }

    @PreAuthorize("@access.can('cms:templates:write')")
    @GetMapping("/new")
    public String newForm(@RequestParam(required = false) String widgetCode, Model model) {
        CmsDisplayTemplate template = new CmsDisplayTemplate();
        PageWidgetDefinition selected = widgetCatalog.findByCode(widgetCode)
                .orElseGet(() -> widgetCatalog.findAll().get(0));

        template.setWidgetCode(selected.code());
        template.setName(selected.name() + " — Personalizado");
        template.setTemplateBody(selected.defaultTemplate());
        template.setIsActive(true);

        populateFormModel(model, template, selected, false);
        return "cms/display-templates/form";
    }

    @PreAuthorize("@access.can('cms:templates:write')")
    @PostMapping
    public String create(@ModelAttribute("template") CmsDisplayTemplate form,
                         RedirectAttributes redirectAttrs) {
        try {
            service.create(form);
            redirectAttrs.addFlashAttribute("success", "Plantilla de visualización creada correctamente");
            return "redirect:/admin/cms/display-templates";
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("error", e.getMessage());
            return "redirect:/admin/cms/display-templates/new?widgetCode=" + (form.getWidgetCode() != null ? form.getWidgetCode() : "");
        }
    }

    @PreAuthorize("@access.can('cms:templates:write')")
    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable UUID id, Model model) {
        return service.findById(id).map(template -> {
            PageWidgetDefinition selected = widgetCatalog.findByCode(template.getWidgetCode())
                    .orElseGet(() -> widgetCatalog.findAll().get(0));
            populateFormModel(model, template, selected, true);
            return "cms/display-templates/form";
        }).orElse("redirect:/admin/cms/display-templates");
    }

    @PreAuthorize("@access.can('cms:templates:write')")
    @PostMapping("/{id}")
    public String update(@PathVariable UUID id,
                         @ModelAttribute("template") CmsDisplayTemplate form,
                         RedirectAttributes redirectAttrs) {
        try {
            service.update(id, form);
            redirectAttrs.addFlashAttribute("success", "Plantilla de visualización actualizada correctamente");
            return "redirect:/admin/cms/display-templates";
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("error", e.getMessage());
            return "redirect:/admin/cms/display-templates/" + id + "/edit";
        }
    }

    @PreAuthorize("@access.can('cms:templates:write')")
    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirectAttrs) {
        service.delete(id);
        redirectAttrs.addFlashAttribute("success", "Plantilla de visualización eliminada");
        return "redirect:/admin/cms/display-templates";
    }

    private void populateFormModel(Model model,
                                   CmsDisplayTemplate template,
                                   PageWidgetDefinition selectedWidget,
                                   boolean isEdit) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        model.addAttribute("template", template);
        model.addAttribute("widgets", widgetCatalog.findAll());
        model.addAttribute("widgetsByCategory", widgetCatalog.findAllGroupedByCategory());
        model.addAttribute("selectedWidgetDef", selectedWidget);
        model.addAttribute("sites", siteRepository.findByInstanceId(instanceId));
        model.addAttribute("isEdit", isEdit);
        model.addAttribute("pageTitle", isEdit ? "Editar plantilla de visualización" : "Nueva plantilla de visualización");
    }
}
