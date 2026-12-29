package io.blocktics.lifecycle;

import io.blocktics.lifecycle.domain.AppInstallation;
import io.blocktics.lifecycle.plugin.PluginLoader;
import io.blocktics.lifecycle.repository.AppInstallationRepository;
import io.blocktics.platform.app.PlatformApp;
import io.blocktics.registry.AppRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional
public class AppLifecycleManager {

    private static final Logger log = LoggerFactory.getLogger(AppLifecycleManager.class);

    private final AppInstallationRepository installationRepository;
    private final AppRegistry appRegistry;
    private final DataSource dataSource;
    private final PluginLoader pluginLoader;

    public AppLifecycleManager(AppInstallationRepository installationRepository,
                                AppRegistry appRegistry,
                                DataSource dataSource,
                                PluginLoader pluginLoader) {
        this.installationRepository = installationRepository;
        this.appRegistry = appRegistry;
        this.dataSource = dataSource;
        this.pluginLoader = pluginLoader;
    }

    /**
     * Instala una app para un tenant dado.
     * Llama a app.onInstall(ctx), persiste el registro y deja status = INSTALLED.
     * Idempotente: si ya está instalada, retorna la instalación existente.
     */
    public AppInstallation install(String appName, UUID instanceId, Map<String, Object> config) {
        Optional<AppInstallation> existing = installationRepository.findByInstanceIdAndAppName(instanceId, appName);
        if (existing.isPresent() && existing.get().getStatus() != AppInstallation.AppStatus.UNINSTALLED) {
            log.info("App '{}' ya instalada en instancia {}", appName, instanceId);
            return existing.get();
        }

        PlatformApp app = findApp(appName);

        AppContextImpl ctx = new AppContextImpl(instanceId, dataSource, config);
        try {
            app.onInstall(ctx);
        } catch (Exception e) {
            log.error("Error en onInstall de app '{}': {}", appName, e.getMessage());
            AppInstallation failed = buildInstallation(instanceId, app, config);
            failed.setStatus(AppInstallation.AppStatus.ERROR);
            return installationRepository.save(failed);
        }

        AppInstallation installation = buildInstallation(instanceId, app, config);
        AppInstallation saved = installationRepository.save(installation);
        log.info("App '{}' instalada en instancia {}", appName, instanceId);
        return saved;
    }

    /**
     * Habilita una app previamente instalada.
     * Llama a app.onEnable() y cambia status a ENABLED.
     */
    public AppInstallation enable(String appName, UUID instanceId) {
        AppInstallation installation = findInstallation(appName, instanceId);
        if (installation.isEnabled()) {
            log.debug("App '{}' ya habilitada en instancia {}", appName, instanceId);
            return installation;
        }

        PlatformApp app = findApp(appName);
        try {
            app.onEnable();
        } catch (Exception e) {
            log.error("Error en onEnable de app '{}': {}", appName, e.getMessage());
            throw new IllegalStateException("Error habilitando app '" + appName + "': " + e.getMessage(), e);
        }

        installation.enable();
        AppInstallation saved = installationRepository.save(installation);
        log.info("App '{}' habilitada en instancia {}", appName, instanceId);
        return saved;
    }

    /**
     * Deshabilita una app sin desinstalarla.
     * Llama a app.onDisable() y cambia status a DISABLED.
     */
    public AppInstallation disable(String appName, UUID instanceId) {
        AppInstallation installation = findInstallation(appName, instanceId);

        PlatformApp app = findApp(appName);
        try {
            app.onDisable();
        } catch (Exception e) {
            log.warn("Error en onDisable de app '{}' (continuando con disable): {}", appName, e.getMessage());
        }

        installation.disable();
        AppInstallation saved = installationRepository.save(installation);
        log.info("App '{}' deshabilitada en instancia {}", appName, instanceId);
        return saved;
    }

    /**
     * Desinstala una app para un tenant:
     *   - Llama app.onDisable() si estaba habilitada.
     *   - Marca la instalacion como DISABLED en DB (soft-delete).
     *   - Si es un plugin externo (no bundled), lo descarga de memoria via PluginLoader.
     *   - Desregistra del AppRegistry solo si es plugin externo.
     *
     * Las apps bundled no se eliminan del registry porque son beans de Spring del core.
     */
    public void uninstall(String appName, UUID instanceId) {
        AppInstallation installation = findInstallation(appName, instanceId);

        PlatformApp app = appRegistry.getInstalledApps().stream()
            .filter(a -> a.descriptor().name().equals(appName))
            .findFirst()
            .orElse(null);

        if (app != null) {
            if (installation.isEnabled()) {
                try {
                    app.onDisable();
                } catch (Exception e) {
                    log.warn("Error en onDisable durante uninstall de '{}': {}", appName, e.getMessage());
                }
            }
            AppContextImpl ctx = new AppContextImpl(instanceId, dataSource, installation.getInstallConfig());
            try {
                app.onUninstall(ctx);
            } catch (Exception e) {
                log.warn("Error en onUninstall de '{}': {}", appName, e.getMessage());
            }
        }

        installation.uninstall();
        installationRepository.save(installation);

        // Si es plugin externo, descargar de memoria
        if (pluginLoader.isLoaded(appName)) {
            pluginLoader.unloadPlugin(appName);
            log.info("Plugin externo '{}' descargado tras uninstall en instancia {}", appName, instanceId);
        }

        log.info("App '{}' desinstalada (soft) en instancia {}", appName, instanceId);
    }

    @Transactional(readOnly = true)
    public List<AppInstallation> findByInstance(UUID instanceId) {
        return installationRepository.findByInstanceId(instanceId);
    }

    @Transactional(readOnly = true)
    public List<AppInstallation> findEnabledByInstance(UUID instanceId) {
        return installationRepository.findByInstanceIdAndStatus(instanceId, AppInstallation.AppStatus.ENABLED);
    }

    @Transactional(readOnly = true)
    public Optional<AppInstallation> findInstallationOpt(String appName, UUID instanceId) {
        return installationRepository.findByInstanceIdAndAppName(instanceId, appName);
    }

    @Transactional(readOnly = true)
    public boolean isEnabled(String appName, UUID instanceId) {
        return installationRepository
            .findByInstanceIdAndAppName(instanceId, appName)
            .map(AppInstallation::isEnabled)
            .orElse(false);
    }

    private PlatformApp findApp(String appName) {
        return appRegistry.getInstalledApps().stream()
            .filter(a -> a.descriptor().name().equals(appName))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("App no encontrada en el registry: " + appName));
    }

    private AppInstallation findInstallation(String appName, UUID instanceId) {
        return installationRepository.findByInstanceIdAndAppName(instanceId, appName)
            .orElseThrow(() -> new IllegalStateException(
                "App '" + appName + "' no está instalada en instancia " + instanceId));
    }

    private AppInstallation buildInstallation(UUID instanceId, PlatformApp app, Map<String, Object> config) {
        AppInstallation installation = new AppInstallation();
        installation.setInstanceId(instanceId);
        installation.setAppName(app.descriptor().name());
        installation.setAppVersion(app.descriptor().version());
        installation.setInstallConfig(config);
        return installation;
    }
}
