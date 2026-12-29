package io.blocktics.monitoring.service;

import io.blocktics.platform.app.PlatformApp;
import io.blocktics.registry.AppRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

import java.util.List;

/**
 * Dice a qué app pertenece una clase, por el paquete de su {@link PlatformApp}. Todas comparten un mismo proceso:
 * el paquete es lo único que las distingue al medir.
 */
@Component
public class ComponentResolver {

    /** App (o parte de la plataforma) a la que se le atribuyen peticiones y errores. */
    public record MonitoredComponent(String id, String name) {}

    public static final MonitoredComponent CORE = new MonitoredComponent("core", "Núcleo de BlockTics");
    /** Plugins sin {@link PlatformApp} propia: no hay un nombre que mostrar. */
    public static final MonitoredComponent OTHER = new MonitoredComponent("other", "Otros componentes");

    private static final String PLATFORM_PACKAGE = "io.blocktics.";
    private static final String APPS_PACKAGE = "io.blocktics.apps.";

    private final ObjectProvider<AppRegistry> appRegistry;

    public ComponentResolver(ObjectProvider<AppRegistry> appRegistry) {
        this.appRegistry = appRegistry;
    }

    public List<MonitoredComponent> installedApps() {
        return appRegistry.getObject().getInstalledApps().stream().map(ComponentResolver::toComponent).toList();
    }

    /** Componente dueño de una clase que atiende peticiones. */
    public MonitoredComponent ofHandler(Class<?> type) {
        MonitoredComponent component = ofName(type.getName());
        return component != null ? component : OTHER;
    }

    /** Componente dueño de una clase o un logger; nulo si es de una librería. */
    public MonitoredComponent ofName(String className) {
        MonitoredComponent match = null;
        int longest = 0;
        for (PlatformApp app : appRegistry.getObject().getInstalledApps()) {
            String prefix = ClassUtils.getUserClass(app).getPackageName();
            if (prefix.length() > longest && className.startsWith(prefix + ".")) {
                match = toComponent(app);
                longest = prefix.length();
            }
        }
        if (match != null) return match;
        if (className.startsWith(APPS_PACKAGE)) return OTHER;
        return className.startsWith(PLATFORM_PACKAGE) ? CORE : null;
    }

    private static MonitoredComponent toComponent(PlatformApp app) {
        return new MonitoredComponent("app:" + app.descriptor().name(), app.descriptor().displayName());
    }
}
