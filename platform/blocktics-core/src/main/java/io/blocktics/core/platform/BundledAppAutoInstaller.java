package io.blocktics.core.platform;

import io.blocktics.auth.repository.InstanceRepository;
import io.blocktics.lifecycle.AppLifecycleManager;
import io.blocktics.lifecycle.domain.AppInstallation;
import io.blocktics.platform.app.PlatformApp;
import io.blocktics.registry.AppRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Al arrancar la aplicación, instala y habilita automáticamente todas las apps
 * marcadas como bundled=true para cada instancia que todavía no las tenga.
 *
 * Esto asegura que el primer login de cualquier tenant ya tenga las apps base
 * disponibles sin pasar por el flujo manual de Lifecycle.
 *
 * Apps externas (bundled=false) nunca se auto-instalan — requieren instalación
 * explícita desde /admin/lifecycle.
 */
@Component
public class BundledAppAutoInstaller {

    private static final Logger log = LoggerFactory.getLogger(BundledAppAutoInstaller.class);

    private final AppRegistry appRegistry;
    private final AppLifecycleManager lifecycleManager;
    private final InstanceRepository instanceRepository;

    public BundledAppAutoInstaller(AppRegistry appRegistry,
                                   AppLifecycleManager lifecycleManager,
                                   InstanceRepository instanceRepository) {
        this.appRegistry = appRegistry;
        this.lifecycleManager = lifecycleManager;
        this.instanceRepository = instanceRepository;
    }

    /**
     * Invocado por {@link io.blocktics.core.boot.StartupOrchestrator} en fase post-arranque.
     */
    public void autoInstallBundledApps() {
        List<PlatformApp> bundled = appRegistry.getInstalledApps().stream()
            .filter(app -> app.descriptor().bundled())
            .toList();

        if (bundled.isEmpty()) {
            log.debug("No hay apps bundled registradas — nada que auto-instalar");
            return;
        }

        List<UUID> instanceIds = instanceRepository.findAll().stream()
            .map(i -> i.getId())
            .toList();

        if (instanceIds.isEmpty()) {
            log.debug("No hay instancias — nada que auto-instalar");
            return;
        }

        log.info("Auto-instalando {} apps bundled en {} instancias...",
            bundled.size(), instanceIds.size());

        for (UUID instanceId : instanceIds) {
            for (PlatformApp app : bundled) {
                String appName = app.descriptor().name();
                try {
                    // install() es idempotente — no hace nada si ya está instalada
                    AppInstallation installation = lifecycleManager.install(appName, instanceId, Map.of());

                    // Si se instaló pero no está habilitada, habilitar automáticamente
                    if (!installation.isEnabled()) {
                        lifecycleManager.enable(appName, instanceId);
                        log.info("App bundled '{}' habilitada en instancia {}", appName, instanceId);
                    }
                } catch (Exception e) {
                    log.error("Error auto-instalando app bundled '{}' en instancia {}: {}",
                        appName, instanceId, e.getMessage());
                }
            }
        }

        log.info("Auto-instalación de apps bundled completada");
    }
}
