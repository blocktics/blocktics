package io.blocktics.registry;

import io.blocktics.platform.app.NavContribution;
import io.blocktics.platform.app.PlatformApp;
import io.blocktics.platform.app.SlotContribution;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import java.util.stream.Collectors;

@Component
public class AppRegistry {

    private static final Logger log = LoggerFactory.getLogger(AppRegistry.class);

    private final CopyOnWriteArrayList<PlatformApp> apps;

    public AppRegistry(List<PlatformApp> apps) {
        this.apps = new CopyOnWriteArrayList<>(apps);
        log.info("AppRegistry inicializado con {} apps: {}", apps.size(),
            apps.stream().map(a -> a.descriptor().name()).collect(Collectors.joining(", ")));
    }

    public List<PlatformApp> getInstalledApps() {
        return List.copyOf(apps);
    }

    /**
     * Registra una app dinámicamente (hot-deploy desde JAR).
     * Idempotente: si ya existe una app con el mismo nombre técnico, no la duplica.
     */
    public void registerApp(PlatformApp app) {
        String name = app.descriptor().name();
        if (apps.stream().noneMatch(a -> a.descriptor().name().equals(name))) {
            apps.add(app);
            log.info("App '{}' v{} registrada dinámicamente en AppRegistry", name, app.descriptor().version());
        } else {
            log.warn("App '{}' ya existe en AppRegistry — se omite el registro duplicado", name);
        }
    }

    /**
     * Elimina una app del registry por nombre técnico (hot-undeploy).
     */
    public void unregisterApp(String appName) {
        boolean removed = apps.removeIf(a -> a.descriptor().name().equals(appName));
        if (removed) {
            log.info("App '{}' eliminada del AppRegistry", appName);
        } else {
            log.warn("App '{}' no encontrada en AppRegistry al intentar eliminarla", appName);
        }
    }

    /**
     * Returns all NavContributions sorted by order, for use in the layout sidebar.
     * Callers should filter by user permissions before rendering.
     */
    public List<NavContribution> getAllNavContributions() {
        return apps.stream()
            .flatMap(app -> app.navigation().stream())
            .sorted(Comparator.comparingInt(nav -> nav.order()))
            .collect(Collectors.toList());
    }

    public boolean isInstalled(String appName) {
        return apps.stream().anyMatch(a -> a.descriptor().name().equals(appName));
    }

    /**
     * Retorna todas las SlotContributions para un slotId dado,
     * de apps que pasen el filtro enabledFilter proporcionado por el llamador.
     * Ordenadas por SlotContribution.order().
     *
     * @param slotId        ID del slot destino (ej: "dashboard.widgets")
     * @param enabledFilter predicado que recibe el nombre tecnico de la app y retorna true si esta habilitada
     */
    public List<SlotContribution> getWidgetsForSlot(String slotId, Predicate<String> enabledFilter) {
        return apps.stream()
            .filter(app -> {
                try {
                    return enabledFilter.test(app.descriptor().name());
                } catch (Exception e) {
                    return false;
                }
            })
            .flatMap(app -> app.widgets().stream())
            .filter(w -> slotId.equals(w.slotId()))
            .sorted(Comparator.comparingInt(SlotContribution::order))
            .collect(Collectors.toList());
    }
}
