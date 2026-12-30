package io.blocktics.lifecycle.web;

import io.blocktics.lifecycle.AppLifecycleManager;
import io.blocktics.lifecycle.domain.AppInstallation;
import io.blocktics.lifecycle.plugin.InstalledPlugin;
import io.blocktics.lifecycle.plugin.PluginLoadException;
import io.blocktics.lifecycle.plugin.PluginStorageService;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.registry.AppRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.InputStream;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/admin/lifecycle")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
public class AppLifecycleAdminController {

    private static final Logger log = LoggerFactory.getLogger(AppLifecycleAdminController.class);

    private static final String LIST = "redirect:/admin/lifecycle";
    private static final String REVIEW = "redirect:/admin/lifecycle/review/";

    private final AppLifecycleManager lifecycleManager;
    private final AppRegistry appRegistry;
    private final PlatformAPI platformAPI;
    private final PluginStorageService pluginStorageService;

    public AppLifecycleAdminController(AppLifecycleManager lifecycleManager,
                                        AppRegistry appRegistry,
                                        PlatformAPI platformAPI,
                                        PluginStorageService pluginStorageService) {
        this.lifecycleManager = lifecycleManager;
        this.appRegistry = appRegistry;
        this.platformAPI = platformAPI;
        this.pluginStorageService = pluginStorageService;
    }

    @GetMapping
    public String list(Model model) {
        model.addAttribute("modules", pluginStorageService.listInstalled());
        model.addAttribute("disabledModules", pluginStorageService.listDisabled());
        UUID instanceId;
        try {
            instanceId = platformAPI.currentTenant().instanceId();
        } catch (Exception e) {
            model.addAttribute("errorMessage", "No se pudo resolver la instancia del usuario actual. Asegúrate de que el usuario tiene una instancia asignada.");
            model.addAttribute("rows", List.of());
            return "lifecycle/list";
        }
        if (instanceId == null) {
            model.addAttribute("errorMessage", "Tu usuario no tiene instancia asignada. Ve a Instancias y asigna una.");
            model.addAttribute("rows", List.of());
            return "lifecycle/list";
        }

        List<AppInstallation> installations = lifecycleManager.findByInstance(instanceId);
        Map<String, AppInstallation> installationsByName = installations.stream()
            .collect(Collectors.toMap(AppInstallation::getAppName, i -> i));

        // Combina apps del registry con su estado de instalación
        List<AppRow> rows = appRegistry.getInstalledApps().stream()
            .map(app -> new AppRow(
                app.descriptor().name(),
                app.descriptor().displayName(),
                app.descriptor().version(),
                app.descriptor().description(),
                app.descriptor().bundled(),
                installationsByName.get(app.descriptor().name())
            ))
            .collect(Collectors.toList());

        model.addAttribute("rows", rows);
        model.addAttribute("instanceId", instanceId);
        return "lifecycle/list";
    }

    @PostMapping("/install")
    public String install(@RequestParam String appName, RedirectAttributes redirectAttrs) {
        try {
            UUID instanceId = platformAPI.currentTenant().instanceId();
            lifecycleManager.install(appName, instanceId, Map.of());
            redirectAttrs.addFlashAttribute("successMessage", "App '" + appName + "' instalada.");
        } catch (Exception e) {
            log.error("Error instalando app '{}': {}", appName, e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/lifecycle";
    }

    @PostMapping("/enable")
    public String enable(@RequestParam String appName, RedirectAttributes redirectAttrs) {
        try {
            UUID instanceId = platformAPI.currentTenant().instanceId();
            lifecycleManager.enable(appName, instanceId);
            redirectAttrs.addFlashAttribute("successMessage", "App '" + appName + "' habilitada.");
        } catch (Exception e) {
            log.error("Error habilitando app '{}': {}", appName, e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/lifecycle";
    }

    @PostMapping("/disable")
    public String disable(@RequestParam String appName, RedirectAttributes redirectAttrs) {
        try {
            UUID instanceId = platformAPI.currentTenant().instanceId();
            lifecycleManager.disable(appName, instanceId);
            redirectAttrs.addFlashAttribute("successMessage", "App '" + appName + "' deshabilitada.");
        } catch (Exception e) {
            log.error("Error deshabilitando app '{}': {}", appName, e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/lifecycle";
    }

    @PostMapping("/uninstall")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public String uninstall(@RequestParam String appName, RedirectAttributes redirectAttrs) {
        try {
            UUID instanceId = platformAPI.currentTenant().instanceId();
            lifecycleManager.uninstall(appName, instanceId);
            redirectAttrs.addFlashAttribute("successMessage", "App '" + appName + "' desinstalada.");
        } catch (Exception e) {
            log.error("Error desinstalando app '{}': {}", appName, e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/lifecycle";
    }

    /**
     * Recibe un JAR y lleva a su revisión. Nada de él se ejecuta hasta confirmar (RULE-PLUGIN-001).
     */
    @PostMapping("/upload")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public String uploadPlugin(@RequestParam("file") MultipartFile file, RedirectAttributes redirectAttrs) {
        if (file.isEmpty()) {
            redirectAttrs.addFlashAttribute("errorMessage", "El archivo está vacío");
            return LIST;
        }
        try (InputStream content = file.getInputStream()) {
            return REVIEW + pluginStorageService.stage(file.getOriginalFilename(), content).token();
        } catch (Exception e) {
            return failed("subir el JAR", e, redirectAttrs);
        }
    }

    @GetMapping("/review/{token}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public String review(@PathVariable String token, Model model, RedirectAttributes redirectAttrs) {
        try {
            model.addAttribute("review", pluginStorageService.review(token));
            return "lifecycle/review";
        } catch (IllegalArgumentException e) {
            return failed("abrir la revisión", e, redirectAttrs);
        }
    }

    @PostMapping("/review/{token}/activate")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public String activate(@PathVariable String token, Principal principal, RedirectAttributes redirectAttrs) {
        Set<String> appsBefore = appNames();
        InstalledPlugin module;
        try {
            module = pluginStorageService.activate(token);
        } catch (Exception e) {
            return failed("activar el módulo", e, redirectAttrs);
        }
        log.info("'{}' activó el módulo '{}' v{}", principal.getName(), module.id(), module.version());
        String message = "Módulo '" + module.id() + "' v" + module.version() + " activado.";
        try {
            // Solo las que aparecen por primera vez: al actualizar se respeta si estaban deshabilitadas.
            UUID instanceId = platformAPI.currentTenant().instanceId();
            for (String app : appNames()) {
                if (!appsBefore.contains(app) && lifecycleManager.findInstallationOpt(app, instanceId).isEmpty()) {
                    lifecycleManager.install(app, instanceId, Map.of());
                    lifecycleManager.enable(app, instanceId);
                }
            }
        } catch (Exception e) {
            log.error("Módulo '{}' cargado, pero su app no se habilitó: {}", module.id(), e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage",
                "El módulo está cargado, pero su app no se pudo habilitar en esta instancia: " + e.getMessage());
        }
        redirectAttrs.addFlashAttribute("successMessage", message);
        return LIST;
    }

    @PostMapping("/review/{token}/discard")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public String discard(@PathVariable String token, RedirectAttributes redirectAttrs) {
        try {
            pluginStorageService.discard(token);
            redirectAttrs.addFlashAttribute("successMessage", "JAR descartado. No se cambió nada.");
        } catch (Exception e) {
            return failed("descartar el JAR", e, redirectAttrs);
        }
        return LIST;
    }

    @PostMapping("/modules/disable")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public String disableModule(@RequestParam String moduleId, Principal principal, RedirectAttributes redirectAttrs) {
        try {
            pluginStorageService.disable(moduleId);
            log.info("'{}' retiró el módulo '{}'", principal.getName(), moduleId);
            redirectAttrs.addFlashAttribute("successMessage",
                "Módulo '" + moduleId + "' retirado. Sus datos se conservan y puedes volver a activarlo.");
        } catch (Exception e) {
            return failed("retirar el módulo", e, redirectAttrs);
        }
        return LIST;
    }

    @PostMapping("/modules/restore")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public String restoreModule(@RequestParam String fileName, RedirectAttributes redirectAttrs) {
        try {
            return REVIEW + pluginStorageService.stageDisabled(fileName).token();
        } catch (Exception e) {
            return failed("recuperar el módulo", e, redirectAttrs);
        }
    }

    /**
     * Vuelve a cargar lo que haya en plugins/enabled/ sin reiniciar el servidor. Ejecuta código nuevo:
     * solo SUPER_ADMIN, como la subida.
     */
    @PostMapping("/scan")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public String scanPlugins(RedirectAttributes redirectAttrs) {
        try {
            var result = pluginStorageService.scanAndLoadEnabled(true);
            redirectAttrs.addFlashAttribute("successMessage", result.loaded().isEmpty()
                ? "No hay módulos cargados desde plugins/enabled/."
                : "Módulos cargados (" + result.loaded().size() + "): " + String.join(", ", result.loaded()));
            if (!result.failed().isEmpty()) {
                redirectAttrs.addFlashAttribute("errorMessage", "Sin cargar — " + String.join(" · ", result.failed()));
            }
        } catch (Exception e) {
            return failed("escanear los módulos", e, redirectAttrs);
        }
        return LIST;
    }

    private Set<String> appNames() {
        return appRegistry.getInstalledApps().stream().map(a -> a.descriptor().name()).collect(Collectors.toSet());
    }

    private String failed(String action, Exception e, RedirectAttributes redirectAttrs) {
        boolean expected = e instanceof PluginLoadException || e instanceof IllegalArgumentException
            || e instanceof IllegalStateException;
        log.error("No se pudo {}: {}", action, e.getMessage(), expected ? null : e);
        redirectAttrs.addFlashAttribute("errorMessage", expected ? e.getMessage()
            : "No se pudo " + action + ". Revisa que el servidor pueda escribir en la carpeta de plugins.");
        return LIST;
    }

    public record AppRow(
        String name,
        String displayName,
        String version,
        String description,
        boolean bundled,
        AppInstallation installation
    ) {
        public boolean isInstalled() {
            return installation != null && installation.getStatus() != AppInstallation.AppStatus.UNINSTALLED;
        }
        public boolean isEnabled() { return installation != null && installation.isEnabled(); }
        public String statusLabel() {
            if (installation == null) return "NO INSTALADA";
            return installation.getStatus().name();
        }
    }
}
