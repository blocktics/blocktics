package io.blocktics.lifecycle.plugin;

import io.blocktics.platform.app.PlatformApp;
import io.blocktics.platform.plugin.PluginManifest;
import io.blocktics.platform.plugin.PluginModuleType;
import io.blocktics.platform.plugin.PluginRuntime.LoadedPluginModule;
import io.blocktics.platform.plugin.SemverRange;
import io.blocktics.registry.AppRegistry;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Archivos JAR de los plugins en disco y su activación en caliente (RULE-PLUGIN-001 a 003).
 *
 * <pre>
 *   plugins/
 *     enabled/        se cargan al arrancar; un solo JAR por módulo
 *     disabled/       retirados desde el panel, se pueden volver a activar
 *     pending/        subidos, a la espera de que alguien confirme su activación
 *     previous/{id}/  versión que había antes de la última actualización
 * </pre>
 *
 * <p>Los métodos que cambian algo son {@code synchronized}: una activación a la vez.</p>
 */
@Service
public class PluginStorageService {

    private static final Logger log = LoggerFactory.getLogger(PluginStorageService.class);

    private static final String PENDING_SEPARATOR = "__";
    private static final Pattern MODULE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._$-]{0,149}");
    private static final Duration PENDING_MAX_AGE = Duration.ofDays(1);
    /** Atributos de MANIFEST.MF que dicen qué ejecutar. */
    private static final String PF4J_ID = "Plugin-Id";
    private static final String PF4J_DEPENDENCIES = "Plugin-Dependencies";

    private final Path pluginsDir;
    private final Path enabledDir;
    private final Path disabledDir;
    private final Path pendingDir;
    private final Path previousDir;
    private final PluginLoader pluginLoader;
    private final Pf4jPluginRuntime pluginRuntime;
    private final AppRegistry appRegistry;
    private final String coreVersion;

    public PluginStorageService(
            @Value("${blocktics.plugins.dir:./plugins}") String pluginsDirStr,
            PluginLoader pluginLoader,
            Pf4jPluginRuntime pluginRuntime,
            AppRegistry appRegistry,
            @Value("${blocktics.marketplace.core-version:2.0.0}") String coreVersion) {
        this.pluginsDir  = Paths.get(pluginsDirStr).toAbsolutePath().normalize();
        this.enabledDir  = pluginsDir.resolve("enabled");
        this.disabledDir = pluginsDir.resolve("disabled");
        this.pendingDir  = pluginsDir.resolve("pending");
        this.previousDir = pluginsDir.resolve("previous");
        this.pluginLoader = pluginLoader;
        this.pluginRuntime = pluginRuntime;
        this.appRegistry = appRegistry;
        this.coreVersion = coreVersion;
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

    // ── Carga desde enabled/ ──

    /** @param failed un mensaje por cada JAR que no se pudo cargar */
    public record ScanResult(List<String> loaded, List<String> failed) {}

    public ScanResult scanAndLoadEnabled() {
        return scanAndLoadEnabled(false);
    }

    /**
     * Carga los JAR de {@code enabled/} por capas (ADR-0061) y según lo que requiere cada uno.
     *
     * @param forceReload descarga antes todo lo cargado: el resultado es exactamente lo que hay en la carpeta
     */
    public synchronized ScanResult scanAndLoadEnabled(boolean forceReload) {
        List<String> loaded = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        if (forceReload) {
            listInstalled().reversed().forEach(p -> unload(p.id()));
        }
        List<Path> waiting = newestPerModule(listJars(enabledDir), failed);
        waiting.sort(Comparator.comparingInt(this::loadOrderOf));

        // Varias vueltas: dentro de una misma capa un módulo puede requerir a otro posterior.
        Map<Path, String> errors = new LinkedHashMap<>();
        boolean progress = true;
        while (progress && !waiting.isEmpty()) {
            progress = false;
            errors.clear();
            for (Path jar : List.copyOf(waiting)) {
                try {
                    InstalledPlugin plugin = load(jar);
                    loaded.add(plugin.id() + " v" + plugin.version());
                    waiting.remove(jar);
                    progress = true;
                } catch (PluginLoadException e) {
                    errors.put(jar, e.getMessage());
                    if (missingRequirements(jar).isEmpty()) {
                        waiting.remove(jar);
                        failed.add(jar.getFileName() + ": " + e.getMessage());
                    }
                }
            }
        }
        waiting.forEach(jar -> failed.add(jar.getFileName() + ": " + errors.get(jar)));
        failed.forEach(message -> log.error("Plugin sin cargar desde enabled/ — {}", message));
        log.info("Escaneo de {}: {} cargados, {} con error", enabledDir, loaded.size(), failed.size());
        return new ScanResult(List.copyOf(loaded), List.copyOf(failed));
    }

    // ── Revisión y activación ──

    /**
     * Guarda un JAR en {@code pending/} y dice qué trae. No ejecuta nada de él.
     */
    public synchronized PluginReview stage(String fileName, InputStream content) throws IOException {
        String safeName = safeJarName(fileName);
        deleteStalePending();
        String token = UUID.randomUUID().toString();
        Path target = pendingDir.resolve(token + PENDING_SEPARATOR + safeName);
        try {
            Files.copy(content, target);
        } catch (IOException e) {
            Files.deleteIfExists(target);
            throw e;
        }
        log.info("JAR '{}' en espera de confirmación", safeName);
        return review(token);
    }

    /** Vuelve a poner a revisión un JAR retirado; sale de {@code disabled/} cuando se active. */
    public synchronized PluginReview stageDisabled(String fileName) throws IOException {
        Path source = disabledDir.resolve(safeJarName(fileName));
        if (!Files.isRegularFile(source)) {
            throw new IllegalArgumentException("Ese módulo ya no está entre los retirados");
        }
        try (InputStream in = Files.newInputStream(source)) {
            return stage(source.getFileName().toString(), in);
        }
    }

    public synchronized PluginReview review(String token) {
        return inspect(token, pendingJar(token));
    }

    public synchronized void discard(String token) throws IOException {
        Files.deleteIfExists(pendingJar(token));
    }

    /**
     * Activa un JAR revisado. Si reemplaza a otra versión, reinicia también los módulos que la usan. Ante
     * cualquier fallo deja el servidor como estaba, con la versión anterior cargada.
     */
    public synchronized InstalledPlugin activate(String token) throws PluginLoadException {
        Path pending = pendingJar(token);
        PluginReview review = inspect(token, pending);
        if (!review.activatable()) {
            throw new PluginLoadException(String.join(" ", review.problems()));
        }

        Optional<InstalledPlugin> previous = find(review.id());
        List<InstalledPlugin> affected = affectedBy(review.id());
        Path backupDir = previousDir.resolve(review.id());
        Path target = enabledDir.resolve(review.fileName());
        Map<Path, Path> backups = new LinkedHashMap<>();
        InstalledPlugin activated;
        boolean placed = false;
        try {
            affected.reversed().forEach(p -> unload(p.id()));
            unload(review.id());
            for (Path old : enabledJarsOf(review.id())) {
                Files.createDirectories(backupDir);
                Path backup = backupDir.resolve(old.getFileName());
                Files.move(old, backup, StandardCopyOption.REPLACE_EXISTING);
                backups.put(backup, old);
            }
            Files.move(pending, target);
            placed = true;
            activated = load(target);
            for (InstalledPlugin dependent : affected) {
                load(dependent.jarPath());
            }
        } catch (IOException | PluginLoadException | RuntimeException e) {
            log.error("Falló la activación de '{}' v{}", review.id(), review.version(), e);
            String reason = shortReason(e);
            List<String> notRestored = restore(review.id(), placed ? target : null, backups, previous, affected);
            if (!notRestored.isEmpty()) {
                throw new PluginLoadException("No se activó '" + review.name() + "': " + reason
                    + ". Tampoco se pudo volver a cargar: " + String.join("; ", notRestored), e);
            }
            throw new PluginLoadException("No se activó '" + review.name() + "': " + reason + ". "
                + previous.map(p -> "Sigue activa la versión " + p.version() + ".")
                    .orElse("El servidor quedó como estaba."), e);
        }
        forgetReplacedCopies(review, backupDir, backups.keySet());
        log.info("Módulo '{}' activado: v{} (antes: {}), reiniciados: {}", review.id(), review.version(),
            review.installedVersion() == null ? "ninguna" : review.installedVersion(), review.restarts());
        return activated;
    }

    /** Descarga un módulo y mueve su JAR a {@code disabled/}. Sus datos no se tocan. */
    public synchronized InstalledPlugin disable(String moduleId) throws IOException {
        InstalledPlugin plugin = find(moduleId)
            .orElseThrow(() -> new IllegalArgumentException("El módulo '" + moduleId + "' no está cargado"));
        if (!plugin.usedBy().isEmpty()) {
            throw new IllegalStateException("No se puede retirar '" + moduleId + "': lo usan "
                + String.join(", ", plugin.usedBy()) + ". Retira primero esos módulos.");
        }
        unload(moduleId);
        for (Path jar : enabledJarsOf(moduleId)) {
            Files.move(jar, disabledDir.resolve(jar.getFileName()), StandardCopyOption.REPLACE_EXISTING);
        }
        log.info("Módulo '{}' retirado; su JAR quedó en disabled/", moduleId);
        return plugin;
    }

    // ── Consulta ──

    /** Módulos cargados, en su orden de carga. */
    public List<InstalledPlugin> listInstalled() {
        List<InstalledPlugin> installed = new ArrayList<>();
        for (LoadedPluginModule m : pluginRuntime.listLoadedModules()) {
            Set<String> usedBy = new LinkedHashSet<>();
            pluginRuntime.dependentsOf(m.id()).forEach(d -> usedBy.add(d.id()));
            usedBy.addAll(legacyDependentsOf(m.id()));
            installed.add(new InstalledPlugin(m.id(), m.version(), formOf(m.moduleType()), m.moduleType().code(),
                m.jarPath(), m.requires(), List.copyOf(usedBy)));
        }
        for (PluginLoader.LoadedPlugin p : pluginLoader.listLoaded()) {
            installed.add(new InstalledPlugin(p.key(), p.version(), formOf(PluginModuleType.LEGACY_APP),
                PluginModuleType.LEGACY_APP.code(), p.jarPath(), p.requires(), legacyDependentsOf(p.appName())));
        }
        return installed;
    }

    public Optional<InstalledPlugin> find(String moduleId) {
        return listInstalled().stream().filter(p -> p.id().equals(moduleId)).findFirst();
    }

    /** Nombres de los JAR retirados. */
    public List<String> listDisabled() {
        return listJars(disabledDir).stream().map(p -> p.getFileName().toString()).toList();
    }

    public Path getEnabledDir()  { return enabledDir; }

    // ── Revisión: detalle ──

    private PluginReview inspect(String token, Path jar) {
        String fileName = jar.getFileName().toString().substring(token.length() + PENDING_SEPARATOR.length());
        List<String> problems = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        PluginManifest manifest = null;
        PluginModuleType type = PluginModuleType.LEGACY_APP;
        String id = null;
        String version = null;
        List<String> requires = List.of();
        try {
            PluginBuildCompatibility.requireCompatibleBuild(jar);
        } catch (RuntimeException e) {
            problems.add(shortReason(e) + ".");
        }
        try {
            manifest = pluginLoader.readPluginManifest(jar).orElse(null);
            type = manifest != null ? manifest.resolvedModuleType() : type;
            id = moduleIdOf(jar);
            requires = requirementsOf(jar);
            version = manifest != null ? manifest.version() : null;
            if (carriesCoreMigrations(jar)) {
                warnings.add("Trae migraciones en db/migration/, la carpeta del core: no se aplicarán. "
                    + "Deben ir en db/plugin-migration/{id}/.");
            }
        } catch (IOException | PluginLoadException | RuntimeException e) {
            problems.add("No es un módulo válido: " + shortReason(e) + ".");
        }

        List<String> missing = pluginRuntime.missingRequirements(requires);
        if (id != null) {
            checkIdentity(id, fileName, problems);
            if (!missing.isEmpty()) {
                problems.add("Falta activar antes: " + String.join(", ", missing) + ".");
            }
        }
        if (manifest == null) {
            if (id != null) {
                warnings.add("No trae plugin.json: no se puede saber qué permisos ni qué versión declara.");
            }
        } else if (!SemverRange.matches(coreVersion, manifest.coreVersionRange())) {
            problems.add("Requiere BlockTics " + manifest.coreVersionRange() + " y este servidor usa " + coreVersion + ".");
        }

        InstalledPlugin current = id == null ? null : find(id).orElse(null);
        if (current != null && version != null && isOlder(version, current.version())) {
            warnings.add("Es una versión anterior a la activa. Si la activa cambió la base de datos, "
                + "esos cambios no se deshacen.");
        }
        return new PluginReview(token, fileName, sizeOf(jar), sha256(jar),
            id, manifest != null && manifest.name() != null ? manifest.name() : id == null ? fileName : id,
            version, manifest == null ? null : manifest.vendor(), manifest == null ? null : manifest.description(),
            formOf(type), type.code(),
            manifest == null ? List.of() : manifest.permissions(), requires, missing,
            manifest == null ? List.of() : manifest.infraRequirements(),
            current == null ? null : current.version(),
            current == null ? List.of() : affectedBy(id).stream().map(InstalledPlugin::id).toList(),
            List.copyOf(problems), List.copyOf(warnings));
    }

    private void checkIdentity(String id, String fileName, List<String> problems) {
        if (!MODULE_ID.matcher(id).matches()) {
            problems.add("Su identificador solo puede llevar letras, números, puntos y guiones.");
            return;
        }
        boolean bundled = appRegistry.getInstalledApps().stream().map(PlatformApp::descriptor)
            .anyMatch(d -> d.bundled() && d.name().equals(id));
        if (bundled) {
            problems.add("'" + id + "' es una app incluida en BlockTics y no se puede reemplazar.");
        }
        Path sameName = enabledDir.resolve(fileName);
        if (Files.exists(sameName) && !id.equals(moduleIdOrNull(sameName))) {
            problems.add("Ya hay otro módulo con el archivo " + fileName + ". Cambia el nombre del JAR.");
        }
    }

    private String moduleIdOf(Path jar) throws IOException, PluginLoadException {
        Optional<PluginManifest> manifest = pluginLoader.readPluginManifest(jar);
        if (manifest.isPresent() && manifest.get().id() != null && !manifest.get().id().isBlank()) {
            if (!isModular(jar)) {
                pluginLoader.readPluginClassName(jar);
            }
            return manifest.get().id().trim();
        }
        String pf4jId = attribute(jar, PF4J_ID);
        return pf4jId != null ? pf4jId : pluginLoader.readPluginClassName(jar);
    }

    private String moduleIdOrNull(Path jar) {
        try {
            return moduleIdOf(jar);
        } catch (IOException | PluginLoadException | RuntimeException e) {
            return null;
        }
    }

    /** Requisitos de plugin.json más los que solo figuran en MANIFEST.MF. */
    private List<String> requirementsOf(Path jar) throws IOException, PluginLoadException {
        List<String> requirements = new ArrayList<>(
            pluginLoader.readPluginManifest(jar).map(PluginManifest::requires).orElse(List.of()));
        String declared = attribute(jar, PF4J_DEPENDENCIES);
        if (declared != null) {
            Arrays.stream(declared.split(",")).map(String::trim)
                .filter(d -> !d.isEmpty() && !d.split("@")[0].endsWith("?"))
                .map(Pf4jPluginRuntime::requirementId)
                .filter(id -> requirements.stream().noneMatch(r -> Pf4jPluginRuntime.requirementId(r).equals(id)))
                .forEach(requirements::add);
        }
        return List.copyOf(requirements);
    }

    private List<String> missingRequirements(Path jar) {
        try {
            return pluginRuntime.missingRequirements(requirementsOf(jar));
        } catch (IOException | PluginLoadException | RuntimeException e) {
            return List.of();
        }
    }

    private static boolean carriesCoreMigrations(Path jar) throws IOException {
        try (JarFile file = new JarFile(jar.toFile())) {
            return file.stream().anyMatch(e -> !e.isDirectory() && e.getName().startsWith("db/migration/"));
        }
    }

    /** Forma de entrega (PLUGIN_STANDARD §9): agrupa los tipos técnicos en lo que ve quien administra. */
    private static String formOf(PluginModuleType type) {
        return switch (type) {
            case APP, LEGACY_APP -> "Aplicación";
            case WIDGET_WEB, CONNECTOR, SITE_INITIALIZER -> "Componente";
            case API, SERVICE, REST, ADMIN_WEB, OBJECTS -> "Parte de una suite";
        };
    }

    // ── Carga y vuelta atrás ──

    private InstalledPlugin load(Path jar) throws PluginLoadException {
        String id;
        try {
            if (isModular(jar)) {
                id = pluginRuntime.loadModule(jar, false).id();
            } else {
                String appName = pluginLoader.loadPlugin(jar).descriptor().name();
                id = pluginLoader.listLoaded().stream().filter(p -> p.appName().equals(appName))
                    .findFirst().orElseThrow().key();
            }
        } catch (RuntimeException e) {
            throw new PluginLoadException(shortReason(e), e);
        }
        return find(id).orElseThrow(() -> new PluginLoadException("El módulo '" + id + "' no quedó cargado"));
    }

    private void unload(String moduleId) {
        if (pluginRuntime.isModuleLoaded(moduleId)) {
            pluginRuntime.unloadModule(moduleId);
        }
        pluginLoader.listLoaded().stream().filter(p -> p.key().equals(moduleId))
            .forEach(p -> pluginLoader.unloadPlugin(p.appName()));
    }

    /**
     * Deja archivos y módulos como antes de activar.
     *
     * @param placed JAR nuevo que llegó a {@code enabled/}, o {@code null} si el fallo fue antes
     * @return lo que no se pudo volver a cargar
     */
    private List<String> restore(String moduleId, Path placed, Map<Path, Path> backups,
                                 Optional<InstalledPlugin> previous, List<InstalledPlugin> affected) {
        List<String> failures = new ArrayList<>();
        affected.reversed().forEach(p -> unload(p.id()));
        unload(moduleId);
        try {
            if (placed != null) {
                Files.deleteIfExists(placed);
            }
            for (Map.Entry<Path, Path> backup : backups.entrySet()) {
                Files.move(backup.getKey(), backup.getValue(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            failures.add("archivos en plugins/ (" + shortReason(e) + ")");
        }
        List<InstalledPlugin> toLoad = new ArrayList<>();
        previous.ifPresent(toLoad::add);
        toLoad.addAll(affected);
        for (InstalledPlugin plugin : toLoad) {
            try {
                load(plugin.jarPath());
            } catch (PluginLoadException e) {
                failures.add(plugin.id() + " (" + e.getMessage() + ")");
            }
        }
        failures.forEach(f -> log.error("No se pudo restaurar {}", f));
        return failures;
    }

    /** Tras activar: queda una sola versión anterior y ninguna copia igual en {@code disabled/}. */
    private void forgetReplacedCopies(PluginReview review, Path backupDir, Set<Path> keep) {
        try {
            if (!keep.isEmpty()) {
                for (Path old : listJars(backupDir)) {
                    if (!keep.contains(old)) {
                        Files.deleteIfExists(old);
                    }
                }
            }
            for (Path retired : listJars(disabledDir)) {
                if (review.sha256().equals(sha256(retired))) {
                    Files.deleteIfExists(retired);
                }
            }
        } catch (IOException e) {
            log.warn("No se pudieron limpiar copias antiguas de '{}': {}", review.id(), e.getMessage());
        }
    }

    private List<InstalledPlugin> affectedBy(String moduleId) {
        List<String> ids = pluginRuntime.affectedBy(moduleId).stream().map(LoadedPluginModule::id).toList();
        return listInstalled().stream().filter(p -> ids.contains(p.id())).toList();
    }

    private List<String> legacyDependentsOf(String name) {
        return pluginLoader.listLoaded().stream()
            .filter(p -> p.requires().stream().anyMatch(r -> Pf4jPluginRuntime.requirementId(r).equals(name)))
            .map(PluginLoader.LoadedPlugin::key).toList();
    }

    // ── Archivos ──

    private Path pendingJar(String token) {
        String safeToken;
        try {
            safeToken = UUID.fromString(token).toString();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Revisión no encontrada");
        }
        return listJars(pendingDir).stream()
            .filter(p -> p.getFileName().toString().startsWith(safeToken + PENDING_SEPARATOR))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException(
                "Ese JAR ya no está pendiente: se activó, se descartó o pasó más de un día. Súbelo de nuevo."));
    }

    private void deleteStalePending() throws IOException {
        Instant limit = Instant.now().minus(PENDING_MAX_AGE);
        for (Path jar : listJars(pendingDir)) {
            boolean ours = jar.getFileName().toString().matches("[0-9a-f-]{36}" + PENDING_SEPARATOR + ".*");
            if (ours && Files.getLastModifiedTime(jar).toInstant().isBefore(limit)) {
                Files.deleteIfExists(jar);
            }
        }
    }

    private List<Path> enabledJarsOf(String moduleId) {
        return listJars(enabledDir).stream().filter(jar -> moduleId.equals(moduleIdOrNull(jar))).toList();
    }

    /** Si hay varios JAR del mismo módulo, solo cuenta el de versión más alta. */
    private List<Path> newestPerModule(List<Path> jars, List<String> ignored) {
        Map<String, Path> byId = new LinkedHashMap<>();
        for (Path jar : jars) {
            String id = moduleIdOrNull(jar);
            String key = id == null ? jar.toString() : id;
            Path other = byId.get(key);
            if (other == null) {
                byId.put(key, jar);
                continue;
            }
            boolean newer = isOlder(versionOf(other), versionOf(jar));
            Path skipped = newer ? other : jar;
            byId.put(key, newer ? jar : other);
            ignored.add(skipped.getFileName() + ": hay otro JAR del mismo módulo, se usa "
                + byId.get(key).getFileName());
        }
        return new ArrayList<>(byId.values());
    }

    private String versionOf(Path jar) {
        try {
            return pluginLoader.readPluginManifest(jar).map(PluginManifest::version).orElse(null);
        } catch (PluginLoadException e) {
            return null;
        }
    }

    private static boolean isOlder(String version, String than) {
        return version != null && than != null && SemverRange.matches(version, "<" + than);
    }

    private void createDirectoryIfAbsent(Path dir) {
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            log.error("No se pudo crear el directorio de plugins '{}': {}", dir, e.getMessage());
        }
    }

    private List<Path> listJars(Path dir) {
        if (!Files.isDirectory(dir)) {
            return new ArrayList<>();
        }
        try (Stream<Path> stream = Files.list(dir)) {
            return new ArrayList<>(stream.filter(p -> p.getFileName().toString().endsWith(".jar")).sorted().toList());
        } catch (IOException e) {
            log.error("Error listando JARs en {}: {}", dir, e.getMessage());
            return new ArrayList<>();
        }
    }

    /** Solo el nombre, sin rutas (también las de Windows) ni caracteres raros. */
    private static String safeJarName(String fileName) {
        String name = fileName == null ? "" : fileName.substring(
            Math.max(fileName.lastIndexOf('/'), fileName.lastIndexOf('\\')) + 1);
        name = name.replaceAll("[^A-Za-z0-9._+-]", "_");
        if (!name.endsWith(".jar") || name.length() > 150) {
            throw new IllegalArgumentException("Solo se admiten archivos .jar con un nombre de hasta 150 caracteres");
        }
        return name;
    }

    private static long sizeOf(Path jar) {
        try {
            return Files.size(jar);
        } catch (IOException e) {
            return 0;
        }
    }

    private static String sha256(Path jar) {
        try (InputStream in = Files.newInputStream(jar)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            for (int read = in.read(buffer); read != -1; read = in.read(buffer)) {
                digest.update(buffer, 0, read);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("No se pudo leer " + jar.getFileName(), e);
        }
    }

    private static String attribute(Path jar, String name) throws IOException {
        try (JarFile file = new JarFile(jar.toFile())) {
            if (file.getManifest() == null) {
                return null;
            }
            Attributes attributes = file.getManifest().getMainAttributes();
            String value = attributes.getValue(name);
            return value == null || value.isBlank() ? null : value.trim();
        }
    }

    /** Causa de fondo en una línea: los mensajes de Spring repiten toda la cadena de beans. */
    private static String shortReason(Throwable e) {
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(e);
        String message = cause.getMessage() == null || cause.getMessage().isBlank()
            ? cause.getClass().getSimpleName()
            : cause instanceof LinkageError || cause instanceof ClassNotFoundException || cause instanceof IOException
                ? cause.getClass().getSimpleName() + ": " + cause.getMessage()
                : cause.getMessage();
        message = message.lines().findFirst().orElse("").strip();
        message = message.length() > 300 ? message.substring(0, 300) + "…" : message;
        return message.endsWith(".") ? message.substring(0, message.length() - 1) : message;
    }

    /** ADR-0061: con {@code Plugin-Id} o un {@code moduleType} lo atiende PF4J; si no, el cargador clásico. */
    private boolean isModular(Path jar) {
        try {
            return attribute(jar, PF4J_ID) != null || pluginLoader.readPluginManifest(jar)
                .map(m -> m.resolvedModuleType() != PluginModuleType.LEGACY_APP).orElse(false);
        } catch (IOException | PluginLoadException | RuntimeException e) {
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
                    case APP, LEGACY_APP -> 90;
                };
            }
        } catch (Exception ignored) {
        }
        return 90;
    }
}
