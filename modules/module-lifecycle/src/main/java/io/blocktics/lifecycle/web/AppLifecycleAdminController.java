package io.blocktics.lifecycle.web;

import io.blocktics.lifecycle.AppLifecycleManager;
import io.blocktics.lifecycle.domain.AppInstallation;
import io.blocktics.lifecycle.plugin.PluginLoadException;
import io.blocktics.lifecycle.plugin.PluginStorageService;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.plugin.PluginRuntime;
import io.blocktics.registry.AppRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/admin/lifecycle")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
public class AppLifecycleAdminController {

    private static final Logger log = LoggerFactory.getLogger(AppLifecycleAdminController.class);

    private final AppLifecycleManager lifecycleManager;
    private final AppRegistry appRegistry;
    private final PlatformAPI platformAPI;
    private final PluginStorageService pluginStorageService;
    private final PluginRuntime pluginRuntime;

    @Autowired
    public AppLifecycleAdminController(AppLifecycleManager lifecycleManager,
                                        AppRegistry appRegistry,
                                        PlatformAPI platformAPI,
                                        PluginStorageService pluginStorageService,
                                        @Autowired(required = false) PluginRuntime pluginRuntime) {
        this.lifecycleManager = lifecycleManager;
        this.appRegistry = appRegistry;
        this.platformAPI = platformAPI;
        this.pluginStorageService = pluginStorageService;
        this.pluginRuntime = pluginRuntime;
    }

    @GetMapping
    public String list(Model model) {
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
        model.addAttribute("loadedModules", pluginRuntime != null ? pluginRuntime.listLoadedModules() : List.of());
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
     * Recibe un JAR via multipart, lo guarda en pending/ y lo activa inmediatamente.
     * Solo SUPER_ADMIN puede subir plugins.
     */
    @PostMapping("/upload")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public String uploadPlugin(@RequestParam("file") MultipartFile file,
                               RedirectAttributes redirectAttrs) {
        String originalName = file.getOriginalFilename();
        if (originalName == null || !originalName.endsWith(".jar")) {
            redirectAttrs.addFlashAttribute("errorMessage", "Solo se permiten archivos .jar");
            return "redirect:/admin/lifecycle";
        }
        if (file.isEmpty()) {
            redirectAttrs.addFlashAttribute("errorMessage", "El archivo esta vacio");
            return "redirect:/admin/lifecycle";
        }
        try {
            byte[] bytes = file.getBytes();
            pluginStorageService.saveToPending(originalName, bytes);
            String activated = pluginStorageService.activateAnyFromPending(originalName);
            redirectAttrs.addFlashAttribute("successMessage",
                "Módulo '" + activated + "' cargado correctamente en caliente.");
        } catch (PluginLoadException e) {
            log.error("Error cargando plugin '{}': {}", originalName, e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage", "Error al cargar el plugin: " + e.getMessage());
        } catch (Exception e) {
            log.error("Error subiendo plugin '{}': {}", originalName, e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage", "Error inesperado: " + e.getMessage());
        }
        return "redirect:/admin/lifecycle";
    }

    /**
     * Escanea el directorio de plugins habilitados (plugins/enabled/) y carga o recarga
     * los JARs en caliente sin reiniciar el servidor. Ejecuta código nuevo: solo SUPER_ADMIN, como la subida.
     */
    @PostMapping("/scan")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public String scanPlugins(RedirectAttributes redirectAttrs) {
        try {
            var loaded = pluginStorageService.scanAndLoadEnabled(true);
            if (!loaded.isEmpty()) {
                redirectAttrs.addFlashAttribute("successMessage",
                    "Escaneo completado. Se sincronizaron " + loaded.size() + " plugin(s): " +
                    loaded.stream().map(a -> a.descriptor().name()).collect(Collectors.joining(", ")));
            } else {
                redirectAttrs.addFlashAttribute("successMessage",
                    "Escaneo completado. No se encontraron nuevos plugins en plugins/enabled/");
            }
        } catch (Exception e) {
            log.error("Error al escanear directorio de plugins: {}", e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage", "Error al escanear plugins: " + e.getMessage());
        }
        return "redirect:/admin/lifecycle";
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
