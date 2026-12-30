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
import org.pf4j.PluginClassLoader;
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
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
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
    private final AtomicLong loadSequence = new AtomicLong();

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

        String pf4jPluginId = startInPf4j(jarPath, jarName);

        PluginWrapper wrapper = pluginManager.getPlugin(pf4jPluginId);
        String moduleId = requestedId != null ? requestedId : pf4jPluginId;
        String version = manifest != null && manifest.version() != null
            ? manifest.version()
            : wrapper.getDescriptor().getVersion();
        PluginModuleType moduleType = manifest != null
            ? manifest.resolvedModuleType()
            : PluginModuleType.LEGACY_APP;
        // Las de MANIFEST.MF también cuentan: PF4J descarga con el módulo a quien las declare.
        Set<String> requires = new LinkedHashSet<>(manifest != null ? manifest.requires() : List.of());
        wrapper.getDescriptor().getDependencies().stream()
            .filter(d -> !d.isOptional())
            .map(d -> d.getPluginId())
            .filter(id -> requires.stream().noneMatch(r -> requirementId(r).equals(id)))
            .forEach(requires::add);

        AnnotationConfigApplicationContext childContext = null;
        List<String> exportedBeanNames = new ArrayList<>();
        try {
            childContext = bootstrapChildContext(wrapper, manifest, jarPath);
            if (childContext != null) {
                if (moduleType == PluginModuleType.SERVICE || moduleType == PluginModuleType.CONNECTOR
                        || moduleType == PluginModuleType.APP || moduleType == PluginModuleType.LEGACY_APP) {
                    exportedBeanNames.addAll(exportServiceBeansToSharedContext(moduleId, childContext));
                }
                springBridge.registerFromContext(moduleId, childContext);
            }
        } catch (RuntimeException e) {
            cleanupOnFailure(moduleId, pf4jPluginId, childContext, exportedBeanNames);
            throw e;
        } catch (LinkageError e) {
            // Clases que faltan o compiladas para otra versión de Java: no es una RuntimeException.
            cleanupOnFailure(moduleId, pf4jPluginId, childContext, exportedBeanNames);
            throw new IllegalStateException("El módulo '" + jarName + "' usa clases que este core no tiene: " + e, e);
        }

        LoadedPluginModule descriptor = new LoadedPluginModule(moduleId, version, moduleType, jarPath, List.copyOf(requires));
        activeModules.put(moduleId, new ActiveModule(descriptor, pf4jPluginId, childContext, exportedBeanNames,
            loadSequence.incrementAndGet()));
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
        return inLoadOrder(activeModules.values());
    }

    /** Módulos que dejarían de funcionar sin este: lo declaran como requisito o usan uno de sus servicios. */
    List<LoadedPluginModule> dependentsOf(String moduleId) {
        ActiveModule target = activeModules.get(moduleId);
        if (target == null) {
            return List.of();
        }
        return inLoadOrder(activeModules.values().stream().filter(m -> m != target && needs(m, target)).toList());
    }

    /**
     * Módulos que hay que reiniciar al cambiar este, en su orden de carga. Incluye, además de los dependientes
     * (y los de ellos), a quien comparte un {@code -api} con él: puede consumir su servicio sin declararlo.
     */
    List<LoadedPluginModule> affectedBy(String moduleId) {
        ActiveModule target = activeModules.get(moduleId);
        if (target == null) {
            return List.of();
        }
        Set<ActiveModule> affected = new LinkedHashSet<>();
        List<ActiveModule> queue = new ArrayList<>(List.of(target));
        while (!queue.isEmpty()) {
            ActiveModule current = queue.removeFirst();
            for (ActiveModule other : activeModules.values()) {
                if (other != target && !affected.contains(other)
                        && (needs(other, current) || sharesApi(other, current))) {
                    affected.add(other);
                    queue.add(other);
                }
            }
        }
        return inLoadOrder(affected);
    }

    /** Cargadores de clases de los módulos activos, en su orden de carga. */
    List<ClassLoader> moduleClassLoaders() {
        return inLoadOrder(activeModules.values()).stream()
            .map(m -> activeModules.get(m.id()))
            .filter(Objects::nonNull)
            .map(m -> pluginManager.getPluginClassLoader(m.pf4jPluginId()))
            .filter(Objects::nonNull)
            .toList();
    }

    /** Requisitos sin cumplir en este momento, tal como están escritos en el manifiesto. */
    List<String> missingRequirements(Collection<String> requirements) {
        return requirements.stream().filter(req -> !isSatisfied(req)).toList();
    }

    static String requirementId(String requirement) {
        int at = requirement.indexOf('@');
        String id = (at < 0 ? requirement : requirement.substring(0, at)).trim();
        return id.endsWith("?") ? id.substring(0, id.length() - 1) : id;
    }

    private static List<LoadedPluginModule> inLoadOrder(Collection<ActiveModule> modules) {
        return modules.stream()
            .sorted(Comparator.comparingLong(ActiveModule::sequence))
            .map(ActiveModule::descriptor)
            .toList();
    }

    private static boolean needs(ActiveModule module, ActiveModule target) {
        if (module.descriptor().requires().stream().anyMatch(r -> requirementId(r).equals(target.descriptor().id()))) {
            return true;
        }
        if (module.childContext() == null) {
            return false;
        }
        DefaultListableBeanFactory beans = module.childContext().getDefaultListableBeanFactory();
        return target.exportedBeanNames().stream().anyMatch(name -> beans.getDependentBeans(name).length > 0);
    }

    private boolean sharesApi(ActiveModule module, ActiveModule target) {
        if (target.exportedBeanNames().isEmpty()) {
            return false;
        }
        List<String> targetApis = target.descriptor().requires().stream().map(Pf4jPluginRuntime::requirementId)
            .filter(id -> activeModules.containsKey(id)
                && activeModules.get(id).descriptor().moduleType() == PluginModuleType.API)
            .toList();
        return module.descriptor().requires().stream().map(Pf4jPluginRuntime::requirementId)
            .anyMatch(targetApis::contains);
    }

    private boolean isSatisfied(String requirement) {
        String id = requirementId(requirement);
        ActiveModule active = activeModules.get(id);
        if (active != null) {
            int at = requirement.indexOf('@');
            return at < 0 || SemverRange.matches(active.descriptor().version(), requirement.substring(at + 1));
        }
        return appRegistry.isInstalled(id)
            || appRegistry.getInstalledApps().stream()
                .anyMatch(a -> Arrays.asList(a.descriptor().provides()).contains(id));
    }

    private String startInPf4j(Path jarPath, String jarName) {
        try {
            String id = pluginManager.loadPlugin(jarPath);
            if (id == null) {
                throw new IllegalStateException("PF4J no pudo cargar el JAR '" + jarName
                    + "' (revise Plugin-Id/Plugin-Version en MANIFEST.MF)");
            }
            PluginState state = pluginManager.startPlugin(id);
            if (state != PluginState.STARTED) {
                throw new IllegalStateException("El módulo PF4J '" + id + "' no alcanzó estado STARTED (estado=" + state + ")");
            }
            return id;
        } catch (RuntimeException | LinkageError e) {
            // PF4J puede dejarlo registrado a medias (p. ej. si le falta una dependencia) y bloquear otro intento.
            for (PluginWrapper wrapper : List.copyOf(pluginManager.getPlugins())) {
                if (jarPath.equals(wrapper.getPluginPath())) {
                    try { pluginManager.unloadPlugin(wrapper.getPluginId()); } catch (RuntimeException ignored) {}
                }
            }
            throw e instanceof RuntimeException re ? re : new IllegalStateException(e.toString(), e);
        }
    }

    @PreDestroy
    void shutdown() {
        for (LoadedPluginModule module : listLoadedModules().reversed()) {
            unloadModule(module.id());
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
            Class<?> beanClass = AopUtils.getTargetClass(bean);
            boolean implementsContract = Arrays.stream(beanClass.getInterfaces())
                .anyMatch(iface -> iface.getName().startsWith("io.blocktics.") || comesFromAnotherModule(iface, beanClass));
            if (implementsContract) {
                String sharedName = "plugin_" + moduleId + "_" + beanName;
                if (!sharedFactory.containsSingleton(sharedName)) {
                    sharedFactory.registerSingleton(sharedName, bean);
                    exported.add(sharedName);
                }
            }
        }
        return exported;
    }

    /** La interfaz está en el {@code -api} del que depende el módulo: es un contrato, use el paquete que use. */
    private static boolean comesFromAnotherModule(Class<?> iface, Class<?> beanClass) {
        return iface.getClassLoader() instanceof PluginClassLoader && iface.getClassLoader() != beanClass.getClassLoader();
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

        for (String req : missingRequirements(manifest.requires())) {
            throw new IllegalStateException(
                "El módulo '" + jarName + "' requiere la dependencia '" + req + "', que no está cargada");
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
        List<String> exportedBeanNames,
        long sequence
    ) {}
}
