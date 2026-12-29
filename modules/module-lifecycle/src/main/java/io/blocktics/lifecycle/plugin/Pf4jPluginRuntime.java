package io.blocktics.lifecycle.plugin;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import io.blocktics.platform.plugin.PluginManifest;
import io.blocktics.platform.plugin.PluginModuleType;
import io.blocktics.platform.plugin.PluginRuntime;
import io.blocktics.platform.plugin.SemverRange;
import io.blocktics.registry.AppRegistry;
import jakarta.annotation.PreDestroy;
import org.pf4j.DefaultPluginManager;
import org.pf4j.PluginManager;
import org.pf4j.PluginState;
import org.pf4j.PluginWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

/**
 * Implementación oficial de {@link PluginRuntime} sobre PF4J + sub-contextos Spring hijos (ADR-0061).
 *
 * <ul>
 *   <li>Encapsula PF4J detrás de {@link PluginRuntime} para mantener desacoplado el resto del core.</li>
 *   <li>Resuelve dependencias entre módulos JAR mediante PF4J ({@code Plugin-Dependencies}) y
 *       {@code META-INF/blocktics/plugin.json} ({@code requires}, {@code coreVersionRange}, {@code moduleType}).</li>
 *   <li>Comparte los beans de servicio exportados por módulos {@code service}/{@code connector} en un
 *       contexto padre compartido ({@code pluginsSharedContext}) para que módulos hermanos {@code rest} y
 *       {@code *-web} puedan inyectar interfaces de {@code -api} en caliente.</li>
 *   <li>Al descargar un módulo, revoca rutas, widgets, permisos, endpoints MVC/REST y cierra su
 *       sub-contexto Spring y classloader de PF4J.</li>
 * </ul>
 */
@Service
public class Pf4jPluginRuntime implements PluginRuntime {

    private static final Logger log = LoggerFactory.getLogger(Pf4jPluginRuntime.class);

    private static final String MANIFEST_PLUGIN_CLASS = "BlockTics-Plugin-Class";

    private final ConfigurableApplicationContext rootContext;
    private final AppRegistry appRegistry;
    private final DynamicSpringPluginBridge springBridge;
    private final String coreVersion;
    private final PluginManager pluginManager;
    private final GenericApplicationContext pluginsSharedContext;
    private final JsonMapper manifestMapper;

    private final Map<String, ActiveModule> activeModules = new ConcurrentHashMap<>();

    @Autowired
    public Pf4jPluginRuntime(
            ConfigurableApplicationContext rootContext,
            AppRegistry appRegistry,
            DynamicSpringPluginBridge springBridge,
            @Value("${blocktics.marketplace.core-version:2.0.0}") String coreVersion,
            @Value("${blocktics.plugins.dir:plugins/enabled}") String pluginsDir) {
        this(rootContext, appRegistry, springBridge, coreVersion,
            new DefaultPluginManager(Path.of(pluginsDir)));
    }

    Pf4jPluginRuntime(
            ConfigurableApplicationContext rootContext,
            AppRegistry appRegistry,
            DynamicSpringPluginBridge springBridge,
            String coreVersion,
            PluginManager pluginManager) {
        this.rootContext = rootContext;
        this.appRegistry = appRegistry;
        this.springBridge = springBridge;
        this.coreVersion = coreVersion;
        this.pluginManager = pluginManager;
        this.manifestMapper = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

        this.pluginsSharedContext = new GenericApplicationContext();
        this.pluginsSharedContext.setParent(rootContext);
        this.pluginsSharedContext.refresh();
    }

    @Override
    public synchronized LoadedPluginModule loadModule(Path jarPath, boolean reloadIfExists) {
        if (jarPath == null) {
            throw new IllegalArgumentException("jarPath no puede ser nulo");
        }
        String jarName = jarPath.getFileName().toString();
        PluginBuildCompatibility.requireCompatibleBuild(jarPath);
        PluginManifest manifest = readManifest(jarPath).orElse(null);
        if (manifest != null) {
            validateManifest(manifest, jarName);
        }

        String requestedId = manifest != null && manifest.id() != null && !manifest.id().isBlank()
            ? manifest.id().trim()
            : null;

        if (requestedId != null && activeModules.containsKey(requestedId)) {
            if (reloadIfExists) {
                unloadModule(requestedId);
            } else {
                throw new IllegalStateException(
                    "El módulo '" + requestedId + "' ya está cargado. Descargue primero antes de recargar.");
            }
        }

        String pf4jPluginId = pluginManager.loadPlugin(jarPath);
        if (pf4jPluginId == null) {
            throw new IllegalStateException("PF4J no pudo cargar el JAR '" + jarName + "' (revise Plugin-Id/Plugin-Version en MANIFEST.MF)");
        }

        PluginState state = pluginManager.startPlugin(pf4jPluginId);
        if (state != PluginState.STARTED) {
            pluginManager.unloadPlugin(pf4jPluginId);
            throw new IllegalStateException("El módulo PF4J '" + pf4jPluginId + "' no alcanzó estado STARTED (estado=" + state + ")");
        }

        PluginWrapper wrapper = pluginManager.getPlugin(pf4jPluginId);
        String moduleId = requestedId != null ? requestedId : pf4jPluginId;
        String version = manifest != null && manifest.version() != null
            ? manifest.version()
            : wrapper.getDescriptor().getVersion();
        PluginModuleType moduleType = manifest != null
            ? manifest.resolvedModuleType()
            : PluginModuleType.LEGACY_APP;
        List<String> requires = manifest != null ? manifest.requires() : List.of();

        AnnotationConfigApplicationContext childContext = null;
        List<String> exportedBeanNames = new ArrayList<>();
        try {
            childContext = bootstrapChildContext(wrapper, manifest, jarPath);
            if (childContext != null) {
                if (moduleType == PluginModuleType.SERVICE || moduleType == PluginModuleType.CONNECTOR
                        || moduleType == PluginModuleType.LEGACY_APP) {
                    exportedBeanNames.addAll(exportServiceBeansToSharedContext(moduleId, childContext));
                }
                springBridge.registerFromContext(moduleId, childContext);
            }
        } catch (RuntimeException e) {
            cleanupOnFailure(moduleId, pf4jPluginId, childContext, exportedBeanNames);
            throw e;
        }

        LoadedPluginModule descriptor = new LoadedPluginModule(moduleId, version, moduleType, jarPath, requires);
        activeModules.put(moduleId, new ActiveModule(descriptor, pf4jPluginId, childContext, exportedBeanNames));
        log.info("Módulo hot-deploy '{}' ({}) v{} iniciado correctamente vía PF4J", moduleId, moduleType.code(), version);
        return descriptor;
    }

    @Override
    public synchronized void unloadModule(String moduleId) {
        if (moduleId == null || moduleId.isBlank()) {
            return;
        }
        ActiveModule active = activeModules.remove(moduleId.trim());
        if (active == null) {
            log.warn("Intento de descargar módulo no cargado: '{}'", moduleId);
            return;
        }

        // 1. Revocar endpoints, rutas públicas, widgets, permisos y PlatformApp
        springBridge.unregisterOwner(moduleId);

        // 2. Retirar beans exportados del contexto compartido de plugins
        removeExportedBeans(active.exportedBeanNames());

        // 3. Cerrar sub-contexto Spring hijo
        if (active.childContext() != null) {
            try {
                active.childContext().close();
            } catch (Exception e) {
                log.warn("Error cerrando sub-contexto Spring de '{}': {}", moduleId, e.getMessage());
            }
        }

        // 4. Detener y descargar el plugin de PF4J (cierra PluginClassLoader)
        try {
            pluginManager.stopPlugin(active.pf4jPluginId());
            pluginManager.unloadPlugin(active.pf4jPluginId());
        } catch (Exception e) {
            log.warn("Error descargando '{}' de PF4J: {}", moduleId, e.getMessage());
        }

        log.info("Módulo hot-deploy '{}' descargado completamente", moduleId);
    }

    @Override
    public boolean isModuleLoaded(String moduleId) {
        return moduleId != null && activeModules.containsKey(moduleId.trim());
    }

    @Override
    public Optional<LoadedPluginModule> findModule(String moduleId) {
        if (moduleId == null) {
            return Optional.empty();
        }
        ActiveModule active = activeModules.get(moduleId.trim());
        return active == null ? Optional.empty() : Optional.of(active.descriptor());
    }

    @Override
    public List<LoadedPluginModule> listLoadedModules() {
        return activeModules.values().stream()
            .map(ActiveModule::descriptor)
            .toList();
    }

    @PreDestroy
    void shutdown() {
        for (String id : List.copyOf(activeModules.keySet())) {
            unloadModule(id);
        }
        if (pluginsSharedContext.isActive()) {
            pluginsSharedContext.close();
        }
    }

    private AnnotationConfigApplicationContext bootstrapChildContext(
            PluginWrapper wrapper, PluginManifest manifest, Path jarPath) {
        List<Class<?>> configClasses = new ArrayList<>();
        ClassLoader cl = wrapper.getPluginClassLoader();

        if (manifest != null && manifest.configClass() != null && !manifest.configClass().isBlank()) {
            configClasses.add(loadClassOrThrow(cl, manifest.configClass().trim(), jarPath));
        }

        String legacyAppClass = readManifestAttribute(jarPath, MANIFEST_PLUGIN_CLASS);
        if (legacyAppClass != null && !legacyAppClass.isBlank()) {
            Class<?> appClazz = loadClassOrThrow(cl, legacyAppClass.trim(), jarPath);
            if (!configClasses.contains(appClazz)) {
                configClasses.add(appClazz);
            }
        }

        if (configClasses.isEmpty()) {
            // Módulos puramente -api o -site-initializer declarativos no requieren sub-contexto Spring
            return null;
        }

        AnnotationConfigApplicationContext child = new AnnotationConfigApplicationContext();
        child.setParent(pluginsSharedContext);
        child.setClassLoader(cl);
        child.register(PluginInfrastructureConfig.class);
        for (Class<?> cfg : configClasses) {
            child.register(cfg);
        }
        child.refresh();
        return child;
    }

    private List<String> exportServiceBeansToSharedContext(String moduleId,
                                                           AnnotationConfigApplicationContext childContext) {
        List<String> exported = new ArrayList<>();
        DefaultListableBeanFactory sharedFactory = pluginsSharedContext.getDefaultListableBeanFactory();
        for (String beanName : childContext.getBeanDefinitionNames()) {
            if (!childContext.containsLocalBean(beanName)) {
                continue;
            }
            Object bean = childContext.getBean(beanName);
            boolean implementsBlockticsInterface = Arrays.stream(AopUtils.getTargetClass(bean).getInterfaces())
                .anyMatch(iface -> iface.getName().startsWith("io.blocktics."));
            if (implementsBlockticsInterface) {
                String sharedName = "plugin_" + moduleId + "_" + beanName;
                if (!sharedFactory.containsSingleton(sharedName)) {
                    sharedFactory.registerSingleton(sharedName, bean);
                    exported.add(sharedName);
                }
            }
        }
        return exported;
    }

    private void removeExportedBeans(List<String> exportedBeanNames) {
        DefaultListableBeanFactory sharedFactory = pluginsSharedContext.getDefaultListableBeanFactory();
        for (String name : exportedBeanNames) {
            if (sharedFactory.containsSingleton(name)) {
                sharedFactory.destroySingleton(name);
            }
        }
    }

    private void cleanupOnFailure(String moduleId, String pf4jPluginId,
                                  AnnotationConfigApplicationContext childContext,
                                  List<String> exportedBeanNames) {
        try { springBridge.unregisterOwner(moduleId); } catch (Exception ignored) {}
        try { removeExportedBeans(exportedBeanNames); } catch (Exception ignored) {}
        if (childContext != null) {
            try { childContext.close(); } catch (Exception ignored) {}
        }
        try {
            pluginManager.stopPlugin(pf4jPluginId);
            pluginManager.unloadPlugin(pf4jPluginId);
        } catch (Exception ignored) {}
    }

    private Optional<PluginManifest> readManifest(Path jarPath) {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            JarEntry entry = jar.getJarEntry(PluginManifest.MANIFEST_RESOURCE_PATH);
            if (entry == null) {
                return Optional.empty();
            }
            try (InputStream in = jar.getInputStream(entry)) {
                return Optional.of(manifestMapper.readValue(in, PluginManifest.class));
            }
        } catch (IOException | JacksonException e) {
            throw new IllegalStateException("Error leyendo " + PluginManifest.MANIFEST_RESOURCE_PATH + " en " + jarPath, e);
        }
    }

    private void validateManifest(PluginManifest manifest, String jarName) {
        // Valida moduleType (lanza IllegalArgumentException si no es soportado)
        manifest.resolvedModuleType();

        if (!SemverRange.matches(coreVersion, manifest.coreVersionRange())) {
            throw new IllegalStateException(
                "El módulo '" + jarName + "' requiere blocktics-core " + manifest.coreVersionRange() +
                " pero la versión activa es " + coreVersion);
        }

        for (String req : manifest.requires()) {
            String reqId = req.contains("@") ? req.substring(0, req.indexOf('@')).trim() : req.trim();
            boolean satisfied = activeModules.containsKey(reqId)
                || appRegistry.isInstalled(reqId)
                || appRegistry.getInstalledApps().stream()
                    .anyMatch(a -> Arrays.asList(a.descriptor().provides()).contains(reqId));
            if (!satisfied) {
                throw new IllegalStateException(
                    "El módulo '" + jarName + "' requiere la dependencia '" + req + "', que no está cargada");
            }
        }
    }

    private Class<?> loadClassOrThrow(ClassLoader cl, String className, Path jarPath) {
        try {
            return cl.loadClass(className);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(
                "No se encontró la clase '" + className + "' en el módulo " + jarPath.getFileName(), e);
        }
    }

    private String readManifestAttribute(Path jarPath, String attributeName) {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            Manifest mf = jar.getManifest();
            if (mf == null) return null;
            Attributes attrs = mf.getMainAttributes();
            return attrs.getValue(attributeName);
        } catch (IOException e) {
            return null;
        }
    }

    private record ActiveModule(
        LoadedPluginModule descriptor,
        String pf4jPluginId,
        AnnotationConfigApplicationContext childContext,
        List<String> exportedBeanNames
    ) {}
}
