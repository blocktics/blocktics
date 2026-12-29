package io.blocktics.lifecycle.plugin;

import io.blocktics.platform.app.PlatformApp;
import io.blocktics.platform.plugin.PluginManifest;
import io.blocktics.platform.plugin.PluginModuleType;
import io.blocktics.platform.plugin.PluginRuntime;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.stream.Stream;

/**
 * Gestiona el almacenamiento fisico de JARs de plugins en disco y los escanea
 * al arrancar para cargar automaticamente los plugins habilitados.
 *
 * Estructura de directorios:
 *   plugins/
 *     enabled/   <- JARs activos (se cargan al arrancar)
 *     disabled/  <- JARs deshabilitados (no se cargan al arrancar)
 *     pending/   <- JARs subidos via upload, pendientes de activar
 */
@Service
public class PluginStorageService {

    private static final Logger log = LoggerFactory.getLogger(PluginStorageService.class);

    private final Path pluginsDir;
    private final Path enabledDir;
    private final Path disabledDir;
    private final Path pendingDir;
    private final PluginLoader pluginLoader;
    private final PluginRuntime pluginRuntime;

    public PluginStorageService(String pluginsDirStr, PluginLoader pluginLoader) {
        this(pluginsDirStr, pluginLoader, null);
    }

    @Autowired
    public PluginStorageService(
            @Value("${blocktics.plugins.dir:./plugins}") String pluginsDirStr,
            PluginLoader pluginLoader,
            @Autowired(required = false) PluginRuntime pluginRuntime) {
        this.pluginsDir  = Paths.get(pluginsDirStr).toAbsolutePath().normalize();
        this.enabledDir  = pluginsDir.resolve("enabled");
        this.disabledDir = pluginsDir.resolve("disabled");
        this.pendingDir  = pluginsDir.resolve("pending");
        this.pluginLoader = pluginLoader;
        this.pluginRuntime = pluginRuntime;
    }

    /**
     * Crea los directorios necesarios al arrancar.
     * El escaneo de JARs en {@code enabled/} se ejecuta en fase post-arranque
     * coordinado por {@code StartupOrchestrator} para no bloquear el arranque HTTP.
     */
    @PostConstruct
    public void initialize() {
        createDirectoryIfAbsent(pluginsDir);
        createDirectoryIfAbsent(enabledDir);
        createDirectoryIfAbsent(disabledDir);
        createDirectoryIfAbsent(pendingDir);
        log.info("Plugin storage inicializado en: {}", pluginsDir);
    }

    /**
     * Escanea el directorio enabled/ y carga todos los JARs encontrados.
     */
    public List<PlatformApp> scanAndLoadEnabled() {
        return scanAndLoadEnabled(false);
    }

    /**
     * Escanea el directorio enabled/ y carga todos los JARs encontrados.
     * Si forceReload es true, recarga en caliente los plugins modificados.
     */
    public List<PlatformApp> scanAndLoadEnabled(boolean forceReload) {
        List<Path> jars = listJars(enabledDir);
        List<PlatformApp> loaded = new ArrayList<>();
        if (jars.isEmpty()) {
            log.info("No se encontraron plugins en {}", enabledDir);
            return loaded;
        }
        log.info("Escaneando {} JAR(s) en {} (forceReload={})", jars.size(), enabledDir, forceReload);
        // Ordenar por capa ADR-0061 (api -> service -> connector -> objects -> rest -> widget-web -> admin-web -> legacy)
        jars.sort(Comparator.comparingInt(this::loadOrderOf));

        for (Path jar : jars) {
            try {
                if (pluginRuntime != null && isPf4jModularJar(jar)) {
                    PluginRuntime.LoadedPluginModule mod = pluginRuntime.loadModule(jar, forceReload);
                    log.info("Módulo PF4J '{}' ({}) v{} cargado desde enabled/",
                        mod.id(), mod.moduleType().code(), mod.version());
                } else {
                    PlatformApp app = pluginLoader.loadPlugin(jar, forceReload);
                    loaded.add(app);
                    log.info("Plugin legacy '{}' cargado desde enabled/", app.descriptor().name());
                }
            } catch (Exception e) {
                log.error("Error cargando plugin desde {}: {}", jar.getFileName(), e.getMessage());
            }
        }
        return loaded;
    }

    /**
     * Guarda un JAR en el directorio pending/.
     *
     * @param fileName nombre original del archivo
     * @param content  bytes del JAR
     * @return ruta donde fue guardado
     */
    public Path saveToPending(String fileName, byte[] content) throws IOException {
        validateJarFileName(fileName);
        Path dest = pendingDir.resolve(sanitizeFileName(fileName));
        Files.write(dest, content);
        log.info("Plugin JAR guardado en pending/: {}", dest.getFileName());
        return dest;
    }

    /**
     * Mueve un JAR de pending/ a enabled/ y lo carga en caliente.
     *
     * @param fileName nombre del archivo en pending/
     * @return la instancia de PlatformApp cargada
     */
    public PlatformApp activateFromPending(String fileName) throws IOException, PluginLoadException {
        Path source = pendingDir.resolve(sanitizeFileName(fileName));
        if (!Files.exists(source)) {
            throw new IllegalArgumentException("JAR no encontrado en pending/: " + fileName);
        }
        Path dest = enabledDir.resolve(source.getFileName());
        Files.move(source, dest, StandardCopyOption.REPLACE_EXISTING);
        log.info("Plugin JAR movido de pending/ a enabled/: {}", dest.getFileName());
        return pluginLoader.loadPlugin(dest);
    }

    /**
     * Mueve un JAR modular PF4J (ADR-0061) o legacy desde pending/ a enabled/ y lo activa en caliente.
     */
    public String activateAnyFromPending(String fileName) throws IOException, PluginLoadException {
        Path source = pendingDir.resolve(sanitizeFileName(fileName));
        if (!Files.exists(source)) {
            throw new IllegalArgumentException("JAR no encontrado en pending/: " + fileName);
        }
        Path dest = enabledDir.resolve(source.getFileName());
        Files.move(source, dest, StandardCopyOption.REPLACE_EXISTING);
        log.info("Plugin JAR movido de pending/ a enabled/: {}", dest.getFileName());
        if (pluginRuntime != null && isPf4jModularJar(dest)) {
            try {
                PluginRuntime.LoadedPluginModule mod = pluginRuntime.loadModule(dest, true);
                return mod.id() + " (" + mod.moduleType().code() + ") v" + mod.version();
            } catch (RuntimeException e) {
                throw new PluginLoadException("Error activando módulo PF4J '" + fileName + "': " + e.getMessage(), e);
            }
        }
        PlatformApp app = pluginLoader.loadPlugin(dest);
        return app.descriptor().name() + " v" + app.descriptor().version();
    }

    /**
     * Deshabilita un plugin: lo descarga de memoria y mueve su JAR a disabled/.
     *
     * @param appName nombre tecnico de la app
     * @param jarFileName nombre del archivo JAR en enabled/
     */
    public void disablePlugin(String appName, String jarFileName) throws IOException {
        if (pluginRuntime != null && pluginRuntime.isModuleLoaded(appName)) {
            pluginRuntime.unloadModule(appName);
        }
        if (pluginLoader.isLoaded(appName)) {
            pluginLoader.unloadPlugin(appName);
        }
        Path source = enabledDir.resolve(sanitizeFileName(jarFileName));
        if (Files.exists(source)) {
            Path dest = disabledDir.resolve(source.getFileName());
            Files.move(source, dest, StandardCopyOption.REPLACE_EXISTING);
            log.info("JAR del plugin '{}' movido a disabled/", appName);
        }
    }

    /**
     * Re-habilita un plugin: mueve su JAR de disabled/ a enabled/ y lo carga.
     *
     * @param jarFileName nombre del archivo JAR en disabled/
     * @return la instancia de PlatformApp cargada
     */
    public PlatformApp enablePlugin(String jarFileName) throws IOException, PluginLoadException {
        Path source = disabledDir.resolve(sanitizeFileName(jarFileName));
        if (!Files.exists(source)) {
            throw new IllegalArgumentException("JAR no encontrado en disabled/: " + jarFileName);
        }
        Path dest = enabledDir.resolve(source.getFileName());
        Files.move(source, dest, StandardCopyOption.REPLACE_EXISTING);
        log.info("Plugin JAR movido de disabled/ a enabled/: {}", dest.getFileName());
        return pluginLoader.loadPlugin(dest);
    }

    /**
     * Instala un JAR directamente en enabled/ y lo carga en caliente.
     * Si la carga falla, elimina el archivo para no dejar residuos en disco.
     */
    public PlatformApp installFromBytes(String fileName, byte[] content) throws IOException, PluginLoadException {
        validateJarFileName(fileName);
        Path dest = enabledDir.resolve(sanitizeFileName(fileName));
        Files.write(dest, content);
        try {
            return pluginLoader.loadPlugin(dest, true);
        } catch (PluginLoadException e) {
            Files.deleteIfExists(dest);
            throw e;
        }
    }

    /**
     * Descarga el plugin de memoria y elimina físicamente su JAR del filesystem
     * (enabled/, disabled/ y pending/) para mantener el entorno limpio.
     */
    public boolean removePlugin(String appName, String jarFileName) throws IOException {
        if (pluginRuntime != null && pluginRuntime.isModuleLoaded(appName)) {
            pluginRuntime.unloadModule(appName);
        }
        if (pluginLoader.isLoaded(appName)) {
            pluginLoader.unloadPlugin(appName);
        }
        String safeName = sanitizeFileName(jarFileName);
        boolean deleted = false;
        deleted |= Files.deleteIfExists(enabledDir.resolve(safeName));
        deleted |= Files.deleteIfExists(disabledDir.resolve(safeName));
        deleted |= Files.deleteIfExists(pendingDir.resolve(safeName));
        if (deleted) {
            log.info("JAR '{}' del plugin '{}' eliminado del filesystem", safeName, appName);
        }
        return deleted;
    }

    public Path getEnabledDir()  { return enabledDir; }
    public Path getDisabledDir() { return disabledDir; }
    public Path getPendingDir()  { return pendingDir; }

    // --- helpers ---

    private void createDirectoryIfAbsent(Path dir) {
        try {
            if (!Files.exists(dir)) {
                Files.createDirectories(dir);
                log.debug("Directorio creado: {}", dir);
            }
        } catch (IOException e) {
            log.error("No se pudo crear el directorio de plugins '{}': {}", dir, e.getMessage());
        }
    }

    private List<Path> listJars(Path dir) {
        List<Path> jars = new ArrayList<>();
        if (!Files.isDirectory(dir)) {
            return jars;
        }
        try (Stream<Path> stream = Files.list(dir)) {
            stream.filter(p -> p.getFileName().toString().endsWith(".jar"))
                  .sorted()
                  .forEach(jars::add);
        } catch (IOException e) {
            log.error("Error listando JARs en {}: {}", dir, e.getMessage());
        }
        return jars;
    }

    private void validateJarFileName(String fileName) {
        if (fileName == null || !fileName.endsWith(".jar")) {
            throw new IllegalArgumentException("Solo se permiten archivos .jar");
        }
    }

    private String sanitizeFileName(String fileName) {
        // Eliminar separadores de path para evitar path traversal
        return Paths.get(fileName).getFileName().toString();
    }

    private boolean isPf4jModularJar(Path jarPath) {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            Manifest mf = jar.getManifest();
            if (mf != null) {
                Attributes attrs = mf.getMainAttributes();
                String pluginId = attrs.getValue("Plugin-Id");
                if (pluginId != null && !pluginId.isBlank()) {
                    return true;
                }
            }
        } catch (IOException ignored) {
        }
        try {
            Optional<PluginManifest> manifest = pluginLoader.readPluginManifest(jarPath);
            return manifest.isPresent() && manifest.get().resolvedModuleType() != PluginModuleType.LEGACY_APP;
        } catch (Exception ignored) {
            return false;
        }
    }

    private int loadOrderOf(Path jarPath) {
        try {
            Optional<PluginManifest> manifest = pluginLoader.readPluginManifest(jarPath);
            if (manifest.isPresent()) {
                return switch (manifest.get().resolvedModuleType()) {
                    case API -> 10;
                    case SERVICE -> 20;
                    case CONNECTOR -> 30;
                    case OBJECTS -> 40;
                    case REST -> 50;
                    case WIDGET_WEB -> 60;
                    case ADMIN_WEB -> 70;
                    case SITE_INITIALIZER -> 80;
                    case LEGACY_APP -> 90;
                };
            }
        } catch (Exception ignored) {
        }
        return 90;
    }
}
