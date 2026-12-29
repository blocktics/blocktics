package io.blocktics.backup.archive;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import io.blocktics.backup.crypto.BackupCrypto;
import io.blocktics.platform.backup.BackupCategory;
import io.blocktics.platform.backup.BackupContext;
import io.blocktics.platform.backup.BackupDescriptor;
import io.blocktics.platform.backup.BackupWriter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Construye un paquete determinístico {@code .btbak} (ZIP UTF-8) según ADR-0060 §2.
 *
 * <p>Valida estrictamente toda ruta relativa para prevenir path traversal, calcula SHA-256
 * de cada archivo interno y genera {@code checksums.sha256} y {@code manifest.json} al finalizar.</p>
 */
public class BackupArchiveBuilder {

    public static final String FORMAT_VERSION = "1.0";
    private static final long NORMALIZED_ENTRY_TIME_MS = 1704067200000L; // 2024-01-01T00:00:00Z

    private final ObjectMapper jsonMapper;
    private final ObjectMapper ndjsonMapper;
    private final UUID snapshotId;
    private final String blockticsVersion;
    private final BackupContext context;

    // TreeMap garantiza orden lexicográfico determinístico en el ZIP y en checksums.sha256
    private final TreeMap<String, byte[]> entries = new TreeMap<>();
    private final List<ModuleSummary> moduleSummaries = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();
    private long totalRecords = 0L;

    public BackupArchiveBuilder(ObjectMapper baseMapper, UUID snapshotId, String blockticsVersion, BackupContext context) {
        // Jackson 3: los mappers son inmutables; rebuild() parte de la configuración del mapper base.
        this.jsonMapper = baseMapper.rebuild()
                .enable(SerializationFeature.INDENT_OUTPUT)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .build();
        this.ndjsonMapper = baseMapper.rebuild()
                .disable(SerializationFeature.INDENT_OUTPUT)
                .build();
        this.snapshotId = snapshotId;
        this.blockticsVersion = blockticsVersion != null ? blockticsVersion : "1.0.0";
        this.context = context;
    }

    /**
     * Crea un {@link BackupWriter} acotado al prefijo asignado al contribuidor
     * ({@code platform/} para {@code platform-core} o {@code modules/<moduleId>/} para módulos/apps).
     */
    public ModuleWriterScope openModuleScope(BackupDescriptor descriptor) {
        String baseDir = "platform-core".equals(descriptor.moduleId())
                ? "platform/"
                : "modules/" + descriptor.moduleId() + "/";
        return new ModuleWriterScope(descriptor, baseDir);
    }

    public void addMediaEntry(String storageKey, byte[] content) {
        String normalized = sanitizeRelativePath("media/" + storageKey);
        entries.put(normalized, content);
    }

    public void addWarning(String warning) {
        if (warning != null && !warning.isBlank()) {
            warnings.add(warning.trim());
        }
    }

    public List<String> warnings() {
        return Collections.unmodifiableList(warnings);
    }

    public long totalRecords() {
        return totalRecords;
    }

    public byte[] buildZip() throws IOException {
        List<Map<String, Object>> fileManifest = new ArrayList<>();
        StringBuilder checksums = new StringBuilder();

        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            String path = entry.getKey();
            byte[] content = entry.getValue();
            String sha256 = BackupCrypto.sha256Hex(content);
            checksums.append(sha256).append("  ").append(path).append('\n');

            Map<String, Object> fileInfo = new LinkedHashMap<>();
            fileInfo.put("path", path);
            fileInfo.put("sizeBytes", content.length);
            fileInfo.put("sha256", sha256);
            fileManifest.add(fileInfo);
        }

        byte[] checksumsBytes = checksums.toString().getBytes(StandardCharsets.UTF_8);

        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("formatVersion", FORMAT_VERSION);
        manifest.put("blockticsVersion", blockticsVersion);
        manifest.put("snapshotId", snapshotId.toString());
        manifest.put("createdAt", context.exportedAt().toString());
        manifest.put("scope", context.scope().name());
        manifest.put("instanceId", context.instanceId().toString());
        manifest.put("siteId", context.siteId() != null ? context.siteId().toString() : null);
        manifest.put("categories", context.categories().stream().map(BackupCategory::name).sorted().toList());
        manifest.put("includeMedia", context.includeMedia());
        manifest.put("totalRecords", totalRecords);
        manifest.put("modules", moduleSummaries.stream().map(ModuleSummary::toMap).toList());
        manifest.put("warnings", warnings);
        manifest.put("files", fileManifest);

        byte[] manifestBytes = jsonMapper.writeValueAsBytes(manifest);

        ByteArrayOutputStream baos = new ByteArrayOutputStream(64 * 1024);
        try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            writeZipEntry(zos, "manifest.json", manifestBytes);
            writeZipEntry(zos, "checksums.sha256", checksumsBytes);
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                writeZipEntry(zos, entry.getKey(), entry.getValue());
            }
        }
        return baos.toByteArray();
    }

    private void writeZipEntry(ZipOutputStream zos, String name, byte[] data) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(NORMALIZED_ENTRY_TIME_MS);
        zos.putNextEntry(entry);
        zos.write(data);
        zos.closeEntry();
    }

    static String sanitizeRelativePath(String path) {
        if (path == null || path.isBlank()) {
            throw new IllegalArgumentException("Ruta relativa de respaldo vacía.");
        }
        String normalized = path.replace('\\', '/');
        if (normalized.startsWith("/") || normalized.contains("..") || normalized.contains("//")) {
            throw new IllegalArgumentException("Ruta relativa insegura en respaldo: " + path);
        }
        if (!normalized.matches("[A-Za-z0-9._/-]+")) {
            throw new IllegalArgumentException("Caracteres no permitidos en ruta de respaldo: " + path);
        }
        return normalized;
    }

    public final class ModuleWriterScope implements BackupWriter {
        private final BackupDescriptor descriptor;
        private final String baseDir;
        private final List<String> configFiles = new ArrayList<>();
        private final List<String> dataFiles = new ArrayList<>();
        private long moduleRecordCount = 0L;

        private ModuleWriterScope(BackupDescriptor descriptor, String baseDir) {
            this.descriptor = descriptor;
            this.baseDir = baseDir;
        }

        @Override
        public void writeJson(String relativePath, Object value) throws IOException {
            String fullPath = sanitizeRelativePath(baseDir + relativePath);
            byte[] bytes = jsonMapper.writeValueAsBytes(value);
            entries.put(fullPath, bytes);
            configFiles.add(fullPath);
        }

        @Override
        public NdjsonRecordWriter openNdjson(String relativePath) {
            String fullPath = sanitizeRelativePath(baseDir + relativePath);
            ByteArrayOutputStream buffer = new ByteArrayOutputStream(8192);
            return new NdjsonRecordWriter() {
                private long count = 0L;
                private boolean closed = false;

                @Override
                public void writeRecord(Object record) throws IOException {
                    if (closed) {
                        throw new IOException("NdjsonRecordWriter ya fue cerrado.");
                    }
                    byte[] line = ndjsonMapper.writeValueAsBytes(record);
                    buffer.write(line);
                    buffer.write('\n');
                    count++;
                }

                @Override
                public long count() {
                    return count;
                }

                @Override
                public void close() {
                    if (!closed) {
                        closed = true;
                        entries.put(fullPath, buffer.toByteArray());
                        dataFiles.add(fullPath);
                        moduleRecordCount += count;
                        totalRecords += count;
                    }
                }
            };
        }

        @Override
        public void addWarning(String message) {
            if (message != null && !message.isBlank()) {
                BackupArchiveBuilder.this.addWarning(descriptor.moduleId() + ": " + message.trim());
            }
        }

        public void commit() {
            if (!configFiles.isEmpty() || !dataFiles.isEmpty()) {
                moduleSummaries.add(new ModuleSummary(
                        descriptor.moduleId(),
                        descriptor.label(),
                        descriptor.schemaVersion(),
                        List.copyOf(configFiles),
                        List.copyOf(dataFiles),
                        moduleRecordCount
                ));
            }
        }
    }

    private record ModuleSummary(
            String moduleId,
            String label,
            String schemaVersion,
            List<String> configFiles,
            List<String> dataFiles,
            long recordCount
    ) {
        Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("moduleId", moduleId);
            map.put("label", label);
            map.put("schemaVersion", schemaVersion);
            map.put("configFiles", configFiles);
            map.put("dataFiles", dataFiles);
            map.put("recordCount", recordCount);
            return map;
        }
    }
}
