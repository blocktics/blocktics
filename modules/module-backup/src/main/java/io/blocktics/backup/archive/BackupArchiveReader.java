package io.blocktics.backup.archive;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import io.blocktics.backup.crypto.BackupCrypto;
import io.blocktics.platform.backup.BackupReader;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Lector endurecido de paquetes {@code .btbak} (Fase 2 de ADR-0060 §3.4).
 *
 * <p>Valida antes de exponer cualquier dato:</p>
 * <ul>
 *   <li>Protección contra <strong>Zip Slip</strong> (rechaza rutas absolutas, {@code ..} o caracteres inválidos).</li>
 *   <li>Protección contra <strong>Zip Bomb</strong> (límite de entradas y límite total descomprimido).</li>
 *   <li>Existencia de {@code manifest.json} y verificación de SHA-256 de cada archivo declarado.</li>
 * </ul>
 */
public final class BackupArchiveReader {

    public static final int DEFAULT_MAX_ENTRIES = 50_000;
    public static final long DEFAULT_MAX_UNCOMPRESSED_BYTES = 512L * 1024L * 1024L; // 512 MB

    private final ObjectMapper objectMapper;
    private final Map<String, byte[]> entries;
    private final JsonNode manifest;
    private final List<String> manifestWarnings;
    private final Set<String> moduleIds;

    private BackupArchiveReader(
            ObjectMapper objectMapper,
            Map<String, byte[]> entries,
            JsonNode manifest,
            List<String> manifestWarnings,
            Set<String> moduleIds
    ) {
        this.objectMapper = objectMapper;
        this.entries = entries;
        this.manifest = manifest;
        this.manifestWarnings = manifestWarnings;
        this.moduleIds = moduleIds;
    }

    public static BackupArchiveReader openAndVerify(byte[] zipBytes, ObjectMapper objectMapper) throws IOException {
        return openAndVerify(zipBytes, objectMapper, DEFAULT_MAX_ENTRIES, DEFAULT_MAX_UNCOMPRESSED_BYTES);
    }

    public static BackupArchiveReader openAndVerify(
            byte[] zipBytes,
            ObjectMapper objectMapper,
            int maxEntries,
            long maxUncompressedBytes
    ) throws IOException {
        if (zipBytes == null || zipBytes.length == 0) {
            throw new IllegalArgumentException("El paquete .btbak está vacío.");
        }

        Map<String, byte[]> entries = new LinkedHashMap<>();
        long totalBytes = 0L;
        int entryCount = 0;

        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            byte[] buffer = new byte[8192];
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                entryCount++;
                if (entryCount > maxEntries) {
                    throw new IllegalArgumentException("El paquete excede el límite máximo de archivos permitidos (" + maxEntries + ").");
                }

                String safePath = BackupArchiveBuilder.sanitizeRelativePath(entry.getName());
                if (entries.containsKey(safePath)) {
                    throw new IllegalArgumentException("Entrada duplicada detectada en el paquete: " + safePath);
                }

                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int read;
                while ((read = zis.read(buffer)) != -1) {
                    totalBytes += read;
                    if (totalBytes > maxUncompressedBytes) {
                        throw new IllegalArgumentException(
                                "El paquete excede el tamaño máximo descomprimido permitido (posible Zip Bomb).");
                    }
                    out.write(buffer, 0, read);
                }
                entries.put(safePath, out.toByteArray());
                zis.closeEntry();
            }
        }

        byte[] manifestBytes = entries.get("manifest.json");
        if (manifestBytes == null) {
            throw new IllegalArgumentException("El paquete .btbak no contiene manifest.json.");
        }

        JsonNode manifest = objectMapper.readTree(manifestBytes);
        String formatVersion = manifest.path("formatVersion").asString("");
        if (!"1.0".equals(formatVersion)) {
            throw new IllegalArgumentException("Versión de formato .btbak no soportada: " + formatVersion);
        }

        // Verificar SHA-256 de cada archivo declarado en manifest.json
        JsonNode filesNode = manifest.path("files");
        if (filesNode.isArray()) {
            for (JsonNode fileNode : filesNode) {
                String path = BackupArchiveBuilder.sanitizeRelativePath(fileNode.path("path").asString(""));
                String expectedSha = fileNode.path("sha256").asString("");
                byte[] content = entries.get(path);
                if (content == null) {
                    throw new IllegalArgumentException("Falta archivo declarado en manifest.json: " + path);
                }
                String actualSha = BackupCrypto.sha256Hex(content);
                if (!expectedSha.equalsIgnoreCase(actualSha)) {
                    throw new IllegalArgumentException("Error de integridad SHA-256 en archivo interno: " + path);
                }
            }
        }

        List<String> warnings = new ArrayList<>();
        JsonNode warningsNode = manifest.path("warnings");
        if (warningsNode.isArray()) {
            for (JsonNode w : warningsNode) {
                warnings.add(w.asString(""));
            }
        }

        java.util.LinkedHashSet<String> modules = new java.util.LinkedHashSet<>();
        JsonNode modulesNode = manifest.path("modules");
        if (modulesNode.isArray()) {
            for (JsonNode m : modulesNode) {
                String id = m.path("moduleId").asString("");
                if (!id.isBlank()) {
                    modules.add(id);
                }
            }
        }

        return new BackupArchiveReader(
                objectMapper,
                Collections.unmodifiableMap(entries),
                manifest,
                Collections.unmodifiableList(warnings),
                Collections.unmodifiableSet(modules)
        );
    }

    public JsonNode manifest() {
        return manifest;
    }

    public List<String> manifestWarnings() {
        return manifestWarnings;
    }

    public Set<String> moduleIds() {
        return moduleIds;
    }

    public String sourceScope() {
        return manifest.path("scope").asString("INSTANCE");
    }

    public String sourceInstanceId() {
        return manifest.path("instanceId").asString("");
    }

    public String createdAt() {
        return manifest.path("createdAt").asString("");
    }

    public long totalRecords() {
        return manifest.path("totalRecords").asLong(0L);
    }

    /**
     * Retorna un {@link BackupReader} acotado al prefijo del módulo indicado.
     */
    public BackupReader forModule(String moduleId) {
        String baseDir = "platform-core".equals(moduleId)
                ? "platform/"
                : "modules/" + moduleId + "/";

        return new BackupReader() {
            @Override
            public boolean exists(String relativePath) {
                String full = BackupArchiveBuilder.sanitizeRelativePath(baseDir + relativePath);
                return entries.containsKey(full);
            }

            @Override
            public <T> Optional<T> readJson(String relativePath, Class<T> type) throws IOException {
                String full = BackupArchiveBuilder.sanitizeRelativePath(baseDir + relativePath);
                byte[] bytes = entries.get(full);
                if (bytes == null) {
                    return Optional.empty();
                }
                return Optional.ofNullable(objectMapper.readValue(bytes, type));
            }

            @Override
            public <T> long readNdjson(String relativePath, Class<T> type, Consumer<T> consumer) throws IOException {
                String full = BackupArchiveBuilder.sanitizeRelativePath(baseDir + relativePath);
                byte[] bytes = entries.get(full);
                if (bytes == null) {
                    return 0L;
                }
                long count = 0L;
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (line.isBlank()) {
                            continue;
                        }
                        consumer.accept(objectMapper.readValue(line, type));
                        count++;
                    }
                }
                return count;
            }

            @Override
            public Optional<byte[]> readMedia(String storageKey) {
                return Optional.ofNullable(entries.get("media/" + storageKey));
            }
        };
    }
}
