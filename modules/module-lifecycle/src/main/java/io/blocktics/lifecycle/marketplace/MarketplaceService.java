package io.blocktics.lifecycle.marketplace;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import io.blocktics.lifecycle.plugin.PluginLoadException;
import io.blocktics.lifecycle.plugin.PluginStorageService;
import io.blocktics.platform.app.PlatformApp;
import io.blocktics.platform.plugin.SemverRange;
import io.blocktics.registry.AppRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Servicio del BlockTics Marketplace:
 * - Lee el catálogo de componentes instalables ({@code catalog.json}).
 * - Evalúa compatibilidad con {@code blocktics-core} y estado instalado/disponible.
 * - Descarga JARs únicamente desde registries en allowlist (prevención SSRF),
 *   verifica checksum SHA-256 y tamaño máximo, instala en caliente y remueve
 *   físicamente el JAR al desinstalar.
 */
@Service
public class MarketplaceService {

    private static final Logger log = LoggerFactory.getLogger(MarketplaceService.class);

    private final MarketplaceProperties properties;
    private final PluginStorageService pluginStorageService;
    private final AppRegistry appRegistry;
    private final ResourceLoader resourceLoader;
    private final JsonMapper objectMapper;
    private final HttpClient httpClient;

    public MarketplaceService(MarketplaceProperties properties,
                              PluginStorageService pluginStorageService,
                              AppRegistry appRegistry,
                              ResourceLoader resourceLoader) {
        this.properties = properties;
        this.pluginStorageService = pluginStorageService;
        this.appRegistry = appRegistry;
        this.resourceLoader = resourceLoader;
        // El catálogo viene de fuera: tolerar campos nuevos y null en primitivos (defecto de Jackson 2).
        this.objectMapper = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .build();
        this.httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    }

    public List<CatalogItemView> listCatalog(String query, String category) {
        List<MarketplaceCatalogEntry> entries = loadCatalogEntries();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        String cat = category == null ? "" : category.trim().toLowerCase(Locale.ROOT);

        return entries.stream()
            .filter(e -> cat.isEmpty() || (e.category() != null && e.category().equalsIgnoreCase(cat)))
            .filter(e -> q.isEmpty() || matchesQuery(e, q))
            .map(this::toView)
            .toList();
    }

    public List<String> listCategories() {
        return loadCatalogEntries().stream()
            .map(MarketplaceCatalogEntry::category)
            .filter(c -> c != null && !c.isBlank())
            .distinct()
            .sorted()
            .toList();
    }

    public Optional<MarketplaceCatalogEntry> findById(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        return loadCatalogEntries().stream()
            .filter(e -> id.equals(e.id()))
            .findFirst();
    }

    /**
     * Descarga, verifica integridad (SHA-256 + allowlist + SemVer + dependencias) e instala un plugin.
     */
    public PlatformApp installFromCatalog(String entryId) throws IOException, PluginLoadException {
        MarketplaceCatalogEntry entry = findById(entryId)
            .orElseThrow(() -> new IllegalArgumentException("Componente no encontrado en el catálogo: " + entryId));

        if (!SemverRange.matches(properties.getCoreVersion(), entry.coreVersionRange())) {
            throw new PluginLoadException(
                "El componente '" + entry.name() + "' requiere blocktics-core " + entry.coreVersionRange() +
                " (actual: " + properties.getCoreVersion() + ")");
        }

        if (!entry.hasDownloadArtifact()) {
            throw new PluginLoadException(
                "El componente '" + entry.name() + "' está listado como hoja de ruta y aún no tiene artefacto JAR publicado.");
        }

        validateDependenciesInstalled(entry);

        byte[] jarBytes = downloadArtifactBytes(entry.downloadUrl());
        verifySha256(jarBytes, entry.sha256(), entry.id());

        String fileName = (entry.fileName() != null && entry.fileName().endsWith(".jar"))
            ? entry.fileName()
            : entry.appName() + "-" + entry.version() + ".jar";

        log.info("Instalando componente '{}' v{} desde Marketplace ({} bytes, SHA-256 verificado)",
            entry.id(), entry.version(), jarBytes.length);
        return pluginStorageService.installFromBytes(fileName, jarBytes);
    }

    /**
     * Descarga el plugin de memoria y elimina físicamente el JAR del filesystem.
     */
    public boolean uninstallFromCatalog(String entryId) throws IOException {
        MarketplaceCatalogEntry entry = findById(entryId)
            .orElseThrow(() -> new IllegalArgumentException("Componente no encontrado en el catálogo: " + entryId));

        String fileName = (entry.fileName() != null && entry.fileName().endsWith(".jar"))
            ? entry.fileName()
            : entry.appName() + "-" + entry.version() + ".jar";

        return pluginStorageService.removePlugin(entry.appName(), fileName);
    }

    // --- helpers ---

    List<MarketplaceCatalogEntry> loadCatalogEntries() {
        String url = properties.getCatalogUrl();
        try {
            if (url.startsWith("https://") || url.startsWith("http://")) {
                URI uri = URI.create(url);
                validateAllowedDownloadUri(uri);
                byte[] bytes = fetchHttpBytes(uri);
                return objectMapper.readValue(bytes, new TypeReference<List<MarketplaceCatalogEntry>>() {});
            }
            Resource resource = resourceLoader.getResource(url);
            if (!resource.exists()) {
                log.warn("Catálogo del Marketplace no encontrado en '{}'", url);
                return List.of();
            }
            try (InputStream in = resource.getInputStream()) {
                return objectMapper.readValue(in, new TypeReference<List<MarketplaceCatalogEntry>>() {});
            }
        } catch (Exception e) {
            log.error("Error cargando catálogo del Marketplace desde '{}': {}", url, e.getMessage());
            return List.of();
        }
    }

    byte[] downloadArtifactBytes(String downloadUrl) throws IOException, PluginLoadException {
        URI uri;
        try {
            uri = URI.create(downloadUrl.trim());
        } catch (IllegalArgumentException e) {
            throw new PluginLoadException("URL de descarga inválida: " + downloadUrl, e);
        }

        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if ("file".equals(scheme)) {
            Path path = Path.of(uri);
            if (!Files.isRegularFile(path)) {
                throw new PluginLoadException("Artefacto local no encontrado: " + path.getFileName());
            }
            long size = Files.size(path);
            if (size > properties.getMaxJarSizeBytes()) {
                throw new PluginLoadException("El JAR excede el tamaño máximo permitido (" + properties.getMaxJarSizeBytes() + " bytes)");
            }
            return Files.readAllBytes(path);
        }

        validateAllowedDownloadUri(uri);
        return fetchHttpBytes(uri);
    }

    void validateAllowedDownloadUri(URI uri) throws PluginLoadException {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);

        boolean isLocalhost = "localhost".equals(host) || "127.0.0.1".equals(host);
        if (!"https".equals(scheme) && !("http".equals(scheme) && isLocalhost)) {
            throw new PluginLoadException("Solo se permiten descargas HTTPS desde registries autorizados (recibido: " + scheme + ")");
        }

        boolean allowed = properties.getAllowedDownloadHosts().stream()
            .anyMatch(h -> h != null && h.trim().equalsIgnoreCase(host));
        if (!allowed) {
            throw new PluginLoadException("Host de descarga no autorizado por allowlist: '" + host + "'");
        }
    }

    private byte[] fetchHttpBytes(URI uri) throws IOException, PluginLoadException {
        HttpRequest request = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(30))
            .GET()
            .build();
        try {
            HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new PluginLoadException("Error HTTP " + response.statusCode() + " al descargar artefacto");
            }
            try (InputStream body = response.body()) {
                return readBounded(body, properties.getMaxJarSizeBytes());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PluginLoadException("Descarga interrumpida", e);
        }
    }

    private byte[] readBounded(InputStream in, long maxBytes) throws IOException, PluginLoadException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0;
        int read;
        while ((read = in.read(buffer)) != -1) {
            total += read;
            if (total > maxBytes) {
                throw new PluginLoadException("El JAR descargado excede el límite permitido de " + maxBytes + " bytes");
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    static void verifySha256(byte[] content, String expectedHex, String pluginId) throws PluginLoadException {
        if (expectedHex == null || expectedHex.isBlank()) {
            throw new PluginLoadException("Falta checksum SHA-256 para el plugin '" + pluginId + "'");
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String actualHex = HexFormat.of().formatHex(digest.digest(content));
            if (!actualHex.equalsIgnoreCase(expectedHex.trim())) {
                throw new PluginLoadException(
                    "Checksum SHA-256 inválido para '" + pluginId + "': esperado " + expectedHex + ", obtenido " + actualHex);
            }
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible en JVM", e);
        }
    }

    private void validateDependenciesInstalled(MarketplaceCatalogEntry entry) throws PluginLoadException {
        for (String req : entry.requires()) {
            boolean present = appRegistry.isInstalled(req)
                || appRegistry.getInstalledApps().stream()
                    .anyMatch(a -> java.util.Arrays.asList(a.descriptor().provides()).contains(req));
            if (!present) {
                throw new PluginLoadException(
                    "El componente '" + entry.name() + "' requiere instalar primero la dependencia '" + req + "'");
            }
        }
    }

    private boolean matchesQuery(MarketplaceCatalogEntry e, String q) {
        return containsIgnoreCase(e.name(), q)
            || containsIgnoreCase(e.description(), q)
            || containsIgnoreCase(e.id(), q)
            || containsIgnoreCase(e.category(), q);
    }

    private boolean containsIgnoreCase(String value, String q) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(q);
    }

    private CatalogItemView toView(MarketplaceCatalogEntry entry) {
        boolean installed = appRegistry.isInstalled(entry.appName());
        boolean compatible = SemverRange.matches(properties.getCoreVersion(), entry.coreVersionRange());
        return new CatalogItemView(entry, installed, compatible, entry.hasDownloadArtifact());
    }

    public record CatalogItemView(
        MarketplaceCatalogEntry entry,
        boolean installed,
        boolean compatible,
        boolean installableNow
    ) {}
}
