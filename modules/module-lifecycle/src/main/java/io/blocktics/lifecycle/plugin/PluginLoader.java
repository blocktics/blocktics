package io.blocktics.lifecycle.plugin;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import io.blocktics.platform.app.PlatformApp;
import io.blocktics.platform.plugin.PluginManifest;
import io.blocktics.platform.plugin.SemverRange;
import io.blocktics.registry.AppRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

/**
 * Carga y descarga apps instalables desde JARs externos en caliente (hot-deploy).
 *
 * Protocolo de MANIFEST.MF del plugin JAR:
 *   BlockTics-Plugin-Class: io.blocktics.apps.workflows.WorkflowsApp
 *
 * El loader:
 *   1. Lee el MANIFEST para obtener la clase principal de la app.
 *   2. Instancia la clase via URLClassLoader aislado.
 *   3. Registra la instancia como Spring bean en el BeanFactory del contexto.
 *   4. La agrega al AppRegistry para que sea visible en lifecycle/nav.
 *
 * Los classloaders de cada plugin se mantienen en memoria para permitir unload.
 */
@Service
public class PluginLoader {

    private static final Logger log = LoggerFactory.getLogger(PluginLoader.class);

    /** Atributo requerido en META-INF/MANIFEST.MF del JAR del plugin */
    private static final String MANIFEST_PLUGIN_CLASS = "BlockTics-Plugin-Class";

    private final AppRegistry appRegistry;
    private final ConfigurableApplicationContext applicationContext;
    private final String coreVersion;
    private final JsonMapper manifestMapper;

    /** Mapa de nombre_tecnico → URLClassLoader activo, para poder hacer unload */
    private final Map<String, URLClassLoader> activeClassLoaders = new ConcurrentHashMap<>();

    /** Mapa de nombre_tecnico → nombre de bean en Spring, para poder eliminar el bean */
    private final Map<String, String> activeBeanNames = new ConcurrentHashMap<>();

    /** Plugins activos por nombre técnico, con el archivo del que salieron. */
    private final Map<String, LoadedPlugin> activePlugins = new ConcurrentHashMap<>();

    /** @param key {@code id} de plugin.json o, si no lo trae, su clase principal: identifica al plugin entre versiones */
    record LoadedPlugin(String key, String appName, String version, Path jarPath, List<String> requires) {}

    public PluginLoader(AppRegistry appRegistry,
                        ConfigurableApplicationContext applicationContext) {
        this(appRegistry, applicationContext, "2.0.0");
    }

    @Autowired
    public PluginLoader(AppRegistry appRegistry,
                        ConfigurableApplicationContext applicationContext,
                        @Value("${blocktics.marketplace.core-version:2.0.0}") String coreVersion) {
        this.appRegistry = appRegistry;
        this.applicationContext = applicationContext;
        this.coreVersion = coreVersion;
        this.manifestMapper = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();
    }

    /**
     * Carga un plugin desde un JAR en disco y lo registra en el AppRegistry.
     *
     * @param jarPath ruta absoluta al archivo .jar del plugin
     * @return la instancia de PlatformApp cargada
     * @throws PluginLoadException si el JAR no es valido, falta el manifest, o la clase no implementa PlatformApp
     */
    public PlatformApp loadPlugin(Path jarPath) throws PluginLoadException {
        return loadPlugin(jarPath, false);
    }

    public PlatformApp loadPlugin(Path jarPath, boolean reloadIfExists) throws PluginLoadException {
        String jarName = jarPath.getFileName().toString();
        log.info("Cargando plugin desde JAR: {}", jarPath);

        try {
            PluginBuildCompatibility.requireCompatibleBuild(jarPath);
        } catch (IllegalStateException e) {
            throw new PluginLoadException(e.getMessage(), e);
        }

        // 1. Validar manifiesto declarativo opcional (META-INF/blocktics/plugin.json)
        Optional<PluginManifest> pluginManifest = readPluginManifest(jarPath);
        if (pluginManifest.isPresent()) {
            validatePluginManifest(pluginManifest.get(), jarName);
        }

        // 2. Leer el MANIFEST.MF para obtener la clase principal
        String pluginClassName = readPluginClassName(jarPath);
        log.debug("Clase principal del plugin '{}': {}", jarName, pluginClassName);

        // 2. Crear URLClassLoader aislado con parent = classloader del core
        URLClassLoader pluginClassLoader;
        try {
            URL jarUrl = jarPath.toUri().toURL();
            pluginClassLoader = new URLClassLoader(
                new URL[]{jarUrl},
                Thread.currentThread().getContextClassLoader()
            );
        } catch (Exception e) {
            throw new PluginLoadException("No se pudo crear el classloader para el JAR '" + jarName + "'", e);
        }

        // 3. Cargar e instanciar la clase principal
        PlatformApp app;
        try {
            Class<?> pluginClass = pluginClassLoader.loadClass(pluginClassName);
            if (!PlatformApp.class.isAssignableFrom(pluginClass)) {
                pluginClassLoader.close();
                throw new PluginLoadException(
                    "La clase '" + pluginClassName + "' no implementa PlatformApp");
            }
            app = (PlatformApp) pluginClass.getDeclaredConstructor().newInstance();
        } catch (PluginLoadException e) {
            throw e;
        } catch (Exception | LinkageError e) {
            try { pluginClassLoader.close(); } catch (IOException ignored) {}
            throw new PluginLoadException(
                "Error al instanciar la clase '" + pluginClassName + "' del plugin '" + jarName + "'", e);
        }

        String appName = app.descriptor().name();

        // 4. Verificar si ya está cargado
        if (activeClassLoaders.containsKey(appName)) {
            if (reloadIfExists) {
                log.info("Recargando plugin '{}' (versión anterior descargada)...", appName);
                unloadPlugin(appName);
            } else {
                try { pluginClassLoader.close(); } catch (IOException ignored) {}
                throw new PluginLoadException("El plugin '" + appName + "' ya está cargado. Descargue primero antes de recargar.");
            }
        }

        if (appRegistry.isInstalled(appName)) {
            try { pluginClassLoader.close(); } catch (IOException ignored) {}
            throw new PluginLoadException("Ya existe otra app con el nombre '" + appName + "'");
        }

        // 5. Registrar como Spring bean
        String beanName = "plugin_" + appName;
        ConfigurableListableBeanFactory beanFactory =
            applicationContext.getBeanFactory();
        beanFactory.registerSingleton(beanName, app);
        log.debug("Plugin '{}' registrado como bean Spring con nombre '{}'", appName, beanName);

        // 6. Registrar en AppRegistry
        appRegistry.registerApp(app);

        // 7. Guardar referencias para poder hacer unload
        activeClassLoaders.put(appName, pluginClassLoader);
        activeBeanNames.put(appName, beanName);
        activePlugins.put(appName, new LoadedPlugin(
            pluginManifest.map(PluginManifest::id).filter(id -> !id.isBlank()).orElse(pluginClassName),
            appName, app.descriptor().version(), jarPath,
            pluginManifest.map(PluginManifest::requires).orElse(List.of())));

        log.info("Plugin '{}' v{} cargado exitosamente desde {}", appName, app.descriptor().version(), jarPath);
        return app;
    }

    /**
     * Descarga un plugin activo: lo elimina del AppRegistry y cierra su classloader.
     * Retira también su bean: si se quedara, volver a cargar el plugin fallaría por nombre repetido.
     *
     * @param appName nombre tecnico de la app (descriptor().name())
     */
    public void unloadPlugin(String appName) {
        log.info("Descargando plugin '{}'", appName);

        // Eliminar del AppRegistry
        appRegistry.unregisterApp(appName);

        // Cerrar el classloader
        URLClassLoader classLoader = activeClassLoaders.remove(appName);
        if (classLoader != null) {
            try {
                classLoader.close();
                log.debug("ClassLoader del plugin '{}' cerrado", appName);
            } catch (IOException e) {
                log.warn("No se pudo cerrar el classloader del plugin '{}': {}", appName, e.getMessage());
            }
        } else {
            log.warn("No se encontro classloader activo para el plugin '{}'", appName);
        }

        activePlugins.remove(appName);
        String beanName = activeBeanNames.remove(appName);
        if (beanName != null && applicationContext.getBeanFactory() instanceof DefaultListableBeanFactory beans) {
            beans.destroySingleton(beanName);
        }
        log.info("Plugin '{}' descargado", appName);
    }

    /**
     * Indica si un plugin esta actualmente cargado en memoria.
     */
    public boolean isLoaded(String appName) {
        return activeClassLoaders.containsKey(appName);
    }

    List<LoadedPlugin> listLoaded() {
        return List.copyOf(activePlugins.values());
    }

    /**
     * Lee el manifiesto declarativo {@code META-INF/blocktics/plugin.json} si el JAR lo incluye.
     */
    public Optional<PluginManifest> readPluginManifest(Path jarPath) throws PluginLoadException {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            JarEntry entry = jar.getJarEntry(PluginManifest.MANIFEST_RESOURCE_PATH);
            if (entry == null) {
                return Optional.empty();
            }
            try (InputStream in = jar.getInputStream(entry)) {
                return Optional.of(manifestMapper.readValue(in, PluginManifest.class));
            }
        } catch (IOException | JacksonException e) {
            throw new PluginLoadException(
                "Error leyendo " + PluginManifest.MANIFEST_RESOURCE_PATH + " en '" + jarPath.getFileName() + "'", e);
        }
    }

    private void validatePluginManifest(PluginManifest manifest, String jarName) throws PluginLoadException {
        if (!SemverRange.matches(coreVersion, manifest.coreVersionRange())) {
            throw new PluginLoadException(
                "El plugin '" + jarName + "' requiere blocktics-core " + manifest.coreVersionRange() +
                " pero la versión activa es " + coreVersion);
        }
        for (String required : manifest.requires()) {
            boolean satisfied = appRegistry.isInstalled(required)
                || appRegistry.getInstalledApps().stream()
                    .anyMatch(a -> java.util.Arrays.asList(a.descriptor().provides()).contains(required));
            if (!satisfied) {
                throw new PluginLoadException(
                    "El plugin '" + jarName + "' requiere la dependencia '" + required + "', que no está instalada");
            }
        }
    }

    // --- helpers ---

    String readPluginClassName(Path jarPath) throws PluginLoadException {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            Manifest manifest = jar.getManifest();
            if (manifest == null) {
                throw new PluginLoadException(
                    "El JAR '" + jarPath.getFileName() + "' no contiene META-INF/MANIFEST.MF");
            }
            Attributes mainAttributes = manifest.getMainAttributes();
            String pluginClass = mainAttributes.getValue(MANIFEST_PLUGIN_CLASS);
            if (pluginClass == null || pluginClass.isBlank()) {
                throw new PluginLoadException(
                    "El MANIFEST.MF del JAR '" + jarPath.getFileName() +
                    "' no contiene el atributo '" + MANIFEST_PLUGIN_CLASS + "'");
            }
            return pluginClass.trim();
        } catch (PluginLoadException e) {
            throw e;
        } catch (IOException e) {
            throw new PluginLoadException(
                "No se pudo leer el JAR '" + jarPath.getFileName() + "'", e);
        }
    }
}
