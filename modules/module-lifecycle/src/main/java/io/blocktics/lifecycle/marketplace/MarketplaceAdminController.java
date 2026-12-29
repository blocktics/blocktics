package io.blocktics.lifecycle.marketplace;

import io.blocktics.lifecycle.plugin.PluginLoadException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Panel administrativo del BlockTics Marketplace ({@code /admin/marketplace}).
 * Permite explorar componentes instalables bajo demanda, descargarlos desde registries
 * confiables con verificación SHA-256 y removerlos limpiamente del filesystem.
 */
@Controller
@RequestMapping("/admin/marketplace")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class MarketplaceAdminController {

    private static final Logger log = LoggerFactory.getLogger(MarketplaceAdminController.class);

    private final MarketplaceService marketplaceService;
    private final MarketplaceProperties properties;

    public MarketplaceAdminController(MarketplaceService marketplaceService,
                                      MarketplaceProperties properties) {
        this.marketplaceService = marketplaceService;
        this.properties = properties;
    }

    @GetMapping
    public String catalog(@RequestParam(required = false) String q,
                          @RequestParam(required = false) String category,
                          Model model) {
        model.addAttribute("items", marketplaceService.listCatalog(q, category));
        model.addAttribute("categories", marketplaceService.listCategories());
        model.addAttribute("query", q == null ? "" : q);
        model.addAttribute("selectedCategory", category == null ? "" : category);
        model.addAttribute("coreVersion", properties.getCoreVersion());
        return "lifecycle/marketplace";
    }

    @PostMapping("/install")
    public String install(@RequestParam String entryId, RedirectAttributes redirectAttrs) {
        try {
            var app = marketplaceService.installFromCatalog(entryId);
            redirectAttrs.addFlashAttribute("successMessage",
                "Componente '" + app.descriptor().displayName() + "' v" + app.descriptor().version() +
                " descargado e instalado correctamente.");
        } catch (PluginLoadException | IllegalArgumentException e) {
            log.warn("No se pudo instalar componente '{}': {}", entryId, e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        } catch (Exception e) {
            log.error("Error inesperado instalando componente '{}': {}", entryId, e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage", "Error al instalar el componente: " + e.getMessage());
        }
        return "redirect:/admin/marketplace";
    }

    @PostMapping("/uninstall")
    public String uninstall(@RequestParam String entryId, RedirectAttributes redirectAttrs) {
        try {
            boolean removed = marketplaceService.uninstallFromCatalog(entryId);
            if (removed) {
                redirectAttrs.addFlashAttribute("successMessage",
                    "Componente '" + entryId + "' desinstalado y removido del filesystem.");
            } else {
                redirectAttrs.addFlashAttribute("successMessage",
                    "Componente '" + entryId + "' descargado de memoria.");
            }
        } catch (Exception e) {
            log.error("Error desinstalando componente '{}': {}", entryId, e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage", "Error al desinstalar: " + e.getMessage());
        }
        return "redirect:/admin/marketplace";
    }
}
