package io.blocktics.core.boot;

import io.blocktics.core.platform.BundledAppAutoInstaller;
import io.blocktics.lifecycle.plugin.PluginStorageService;
import io.blocktics.platform.event.PluginsLoadedEvent;
import io.blocktics.registry.AppRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.event.ApplicationStartedEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Orquesta las fases de arranque de BlockTics Core para priorizar una respuesta HTTP rápida
 * y emitir retroalimentación clara del progreso.
 *
 * - En {@link ApplicationStartedEvent}: el servidor web ya está escuchando y responde
 *   {@code /api/v1/system/boot-status} y {@code /actuator/health/liveness}.
 * - En {@link ApplicationReadyEvent}: ejecuta en Virtual Thread (si {@code blocktics.boot.async-post-boot=true})
 *   el escaneo de plugins en disco y la auto-instalación de apps bundled activas.
 */
@Component
public class StartupOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(StartupOrchestrator.class);

    private final BootProgressTracker tracker;
    private final PluginStorageService pluginStorageService;
    private final BundledAppAutoInstaller bundledAppAutoInstaller;
    private final AppRegistry appRegistry;
    private final ApplicationEventPublisher eventPublisher;
    private final boolean asyncPostBoot;
    private final int serverPort;

    public StartupOrchestrator(BootProgressTracker tracker,
                               PluginStorageService pluginStorageService,
                               BundledAppAutoInstaller bundledAppAutoInstaller,
                               AppRegistry appRegistry,
                               ApplicationEventPublisher eventPublisher,
                               @Value("${blocktics.boot.async-post-boot:true}") boolean asyncPostBoot,
                               @Value("${server.port:8081}") int serverPort) {
        this.tracker = tracker;
        this.pluginStorageService = pluginStorageService;
        this.bundledAppAutoInstaller = bundledAppAutoInstaller;
        this.appRegistry = appRegistry;
        this.eventPublisher = eventPublisher;
        this.asyncPostBoot = asyncPostBoot;
        this.serverPort = serverPort;
    }

    @EventListener(ApplicationStartedEvent.class)
    public void onServerStarted() {
        tracker.recordPhase(BootPhase.SECURITY_KERNEL, "Filtros de seguridad y permisos listos");
        tracker.recordPhase(BootPhase.SERVER_LISTENING,
            "HTTP activo en puerto " + serverPort + " — ejecutando tareas post-arranque");
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        Runnable postBoot = this::runPostBootTasks;
        if (asyncPostBoot) {
            Thread.ofVirtual().name("blocktics-post-boot").start(postBoot);
        } else {
            postBoot.run();
        }
    }

    void runPostBootTasks() {
        boolean degraded = false;
        tracker.recordPhase(BootPhase.POST_BOOT_TASKS, "Escaneando plugins habilitados y sincronizando apps");

        try {
            var loadedPlugins = pluginStorageService.scanAndLoadEnabled();
            log.info("[BOOT] Plugins cargados desde disco: {}", loadedPlugins.loaded().size());
            loadedPlugins.failed().forEach(f -> tracker.recordWarning("Plugin sin cargar: " + f));
        } catch (Exception e) {
            degraded = true;
            tracker.recordWarning("Error escaneando plugins habilitados: " + e.getMessage());
        }

        try {
            bundledAppAutoInstaller.autoInstallBundledApps();
        } catch (Exception e) {
            degraded = true;
            tracker.recordWarning("Error en auto-instalación de apps bundled: " + e.getMessage());
        }

        try {
            eventPublisher.publishEvent(new PluginsLoadedEvent());
        } catch (Exception e) {
            degraded = true;
            tracker.recordWarning("Error activando apps y permisos de los plugins cargados: " + e.getMessage());
        }

        List<String> activeApps = appRegistry.getInstalledApps().stream()
            .map(app -> app.descriptor().name() + "@" + app.descriptor().version())
            .sorted()
            .toList();
        tracker.setActiveApps(activeApps);

        if (degraded) {
            tracker.recordPhase(BootPhase.DEGRADED,
                "Operativo con advertencias — apps activas: " + activeApps);
        } else {
            tracker.recordPhase(BootPhase.READY,
                "Listo en http://localhost:" + serverPort + " — apps activas: " + activeApps);
        }

        AvailabilityChangeEvent.publish(eventPublisher, this, ReadinessState.ACCEPTING_TRAFFIC);
    }
}
