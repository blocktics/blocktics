package io.blocktics.apps.cms.web;

import io.blocktics.apps.cms.domain.CmsComponent;
import io.blocktics.apps.cms.dto.CmsComponentDto;
import io.blocktics.apps.cms.service.CmsComponentService;
import io.blocktics.platform.api.PlatformAPI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.UUID;

@Controller
@RequestMapping("/admin/cms/components")
@PreAuthorize("@access.can('cms:components:read')")
public class CmsComponentAdminController {

    private static final Logger log = LoggerFactory.getLogger(CmsComponentAdminController.class);

    private final CmsComponentService componentService;
    private final PlatformAPI platformAPI;

    public CmsComponentAdminController(CmsComponentService componentService, PlatformAPI platformAPI) {
        this.componentService = componentService;
        this.platformAPI = platformAPI;
    }

    @GetMapping
    public String list(Model model) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        model.addAttribute("components", componentService.findByInstance(instanceId));
        return "cms/components/list";
    }

    @PreAuthorize("@access.can('cms:components:write')")
    @GetMapping("/new")
    public String newForm(Model model) {
        model.addAttribute("component", new CmsComponentDto());
        model.addAttribute("types", CmsComponent.ComponentType.values());
        model.addAttribute("pageTitle", "Nuevo componente");
        model.addAttribute("formAction", "/admin/cms/components");
        return "cms/components/form";
    }

    @PreAuthorize("@access.can('cms:components:write')")
    @PostMapping
    public String create(@ModelAttribute CmsComponentDto dto, RedirectAttributes redirectAttrs) {
        try {
            dto.setInstanceId(platformAPI.currentTenant().instanceId());
            componentService.create(dto);
            redirectAttrs.addFlashAttribute("successMessage", "Componente creado correctamente.");
        } catch (Exception e) {
            log.error("Error creando componente: {}", e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/cms/components";
    }

    @PreAuthorize("@access.can('cms:components:write')")
    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable UUID id, Model model) {
        return componentService.findById(id).map(component -> {
            model.addAttribute("component", component);
            model.addAttribute("types", CmsComponent.ComponentType.values());
            model.addAttribute("pageTitle", "Editar: " + component.getName());
            model.addAttribute("formAction", "/admin/cms/components/" + id);
            return "cms/components/form";
        }).orElse("redirect:/admin/cms/components");
    }

    @PreAuthorize("@access.can('cms:components:write')")
    @PostMapping("/{id}")
    public String update(@PathVariable UUID id,
                          @ModelAttribute CmsComponentDto dto,
                          RedirectAttributes redirectAttrs) {
        try {
            componentService.update(id, dto);
            redirectAttrs.addFlashAttribute("successMessage", "Componente actualizado correctamente.");
        } catch (Exception e) {
            log.error("Error actualizando componente {}: {}", id, e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/cms/components";
    }

    @PreAuthorize("@access.can('cms:components:write')")
    @PostMapping("/{id}/toggle")
    public String toggle(@PathVariable UUID id, RedirectAttributes redirectAttrs) {
        try {
            componentService.toggleEnabled(id)
                .ifPresent(c -> redirectAttrs.addFlashAttribute("successMessage",
                    "Componente " + (Boolean.TRUE.equals(c.getEnabled()) ? "habilitado" : "deshabilitado") + "."));
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/cms/components";
    }

    @PreAuthorize("@access.can('cms:components:delete')")
    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirectAttrs) {
        try {
            componentService.delete(id);
            redirectAttrs.addFlashAttribute("successMessage", "Componente eliminado.");
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/cms/components";
    }
}
