package io.blocktics.apps.cms.web;

import io.blocktics.apps.cms.domain.CmsNavigationMenu;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.apps.cms.service.CmsNavigationMenuService;
import io.blocktics.platform.api.PlatformAPI;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.UUID;

@Controller
@RequestMapping("/admin/cms/menus")
@PreAuthorize("@access.can('cms:menus:manage')")
public class CmsMenuAdminController {

    private final CmsNavigationMenuService menuService;
    private final SiteRepository siteRepository;
    private final PlatformAPI platformAPI;

    public CmsMenuAdminController(CmsNavigationMenuService menuService,
                                  SiteRepository siteRepository,
                                  PlatformAPI platformAPI) {
        this.menuService = menuService;
        this.siteRepository = siteRepository;
        this.platformAPI = platformAPI;
    }

    @GetMapping
    public String list(Model model) {
        model.addAttribute("menus", menuService.findAll());
        model.addAttribute("pageTitle", "Menús de Navegación");
        return "cms/menus/list";
    }

    @GetMapping("/new")
    public String newForm(Model model) {
        CmsNavigationMenu menu = new CmsNavigationMenu();
        menu.setItemsJson("""
                [
                  { "label": "Inicio", "pageSlug": "inicio", "children": [] },
                  { "label": "Contacto", "pageSlug": "contacto", "children": [] }
                ]
                """);
        populateForm(model, menu, false);
        return "cms/menus/form";
    }

    @PostMapping
    public String create(@ModelAttribute("menu") CmsNavigationMenu form, RedirectAttributes ra) {
        try {
            menuService.create(form);
            ra.addFlashAttribute("success", "Menú creado correctamente");
            return "redirect:/admin/cms/menus";
        } catch (Exception e) {
            ra.addFlashAttribute("error", e.getMessage());
            return "redirect:/admin/cms/menus/new";
        }
    }

    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable UUID id, Model model) {
        return menuService.findById(id).map(menu -> {
            populateForm(model, menu, true);
            return "cms/menus/form";
        }).orElse("redirect:/admin/cms/menus");
    }

    @PostMapping("/{id}")
    public String update(@PathVariable UUID id,
                         @ModelAttribute("menu") CmsNavigationMenu form,
                         RedirectAttributes ra) {
        try {
            menuService.update(id, form);
            ra.addFlashAttribute("success", "Menú actualizado correctamente");
            return "redirect:/admin/cms/menus";
        } catch (Exception e) {
            ra.addFlashAttribute("error", e.getMessage());
            return "redirect:/admin/cms/menus/" + id + "/edit";
        }
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes ra) {
        menuService.delete(id);
        ra.addFlashAttribute("success", "Menú eliminado");
        return "redirect:/admin/cms/menus";
    }

    private void populateForm(Model model, CmsNavigationMenu menu, boolean isEdit) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        model.addAttribute("menu", menu);
        model.addAttribute("sites", siteRepository.findByInstanceId(instanceId));
        model.addAttribute("isEdit", isEdit);
        model.addAttribute("pageTitle", isEdit ? "Editar Menú" : "Nuevo Menú de Navegación");
    }
}
