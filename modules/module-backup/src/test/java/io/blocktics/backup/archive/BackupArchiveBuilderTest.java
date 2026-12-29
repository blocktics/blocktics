package io.blocktics.backup.archive;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import io.blocktics.backup.crypto.BackupCrypto;
import io.blocktics.platform.backup.BackupCategory;
import io.blocktics.platform.backup.BackupContext;
import io.blocktics.platform.backup.BackupDescriptor;
import io.blocktics.platform.backup.BackupScope;
import io.blocktics.platform.backup.BackupWriter;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BackupArchiveBuilderTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void buildsDeterministicZipWithValidManifestAndChecksums() throws Exception {
        UUID instanceId = UUID.randomUUID();
        UUID snapshotId = UUID.randomUUID();
        BackupContext ctx = new BackupContext(
                instanceId, null, BackupScope.INSTANCE,
                Set.of(BackupCategory.CONFIG, BackupCategory.DATA),
                false, 1024 * 1024, Instant.parse("2026-12-19T12:00:00Z"), UUID.randomUUID()
        );

        BackupArchiveBuilder builder = new BackupArchiveBuilder(mapper, snapshotId, "1.0.0", ctx);

        BackupDescriptor coreDesc = new BackupDescriptor(
                "platform-core", "Core", "1.0.0", 10,
                Set.of(BackupScope.INSTANCE), Set.of(BackupCategory.CONFIG));
        BackupArchiveBuilder.ModuleWriterScope coreWriter = builder.openModuleScope(coreDesc);
        coreWriter.writeJson("module-settings.json", List.of(Map.of("key", "site.title", "value", "BlockTics")));
        coreWriter.addWarning("1 secreto redactado");
        coreWriter.commit();

        BackupDescriptor cmsDesc = new BackupDescriptor(
                "app-cms", "CMS", "1.0.0", 60,
                Set.of(BackupScope.INSTANCE), Set.of(BackupCategory.DATA));
        BackupArchiveBuilder.ModuleWriterScope cmsWriter = builder.openModuleScope(cmsDesc);
        try (BackupWriter.NdjsonRecordWriter ndjson = cmsWriter.openNdjson("pages.ndjson")) {
            ndjson.writeRecord(Map.of("id", "1", "slug", "inicio"));
            ndjson.writeRecord(Map.of("id", "2", "slug", "contacto"));
        }
        cmsWriter.commit();

        byte[] zipBytes = builder.buildZip();
        Map<String, byte[]> entries = readZip(zipBytes);

        assertThat(entries).containsKeys(
                "manifest.json",
                "checksums.sha256",
                "platform/module-settings.json",
                "modules/app-cms/pages.ndjson"
        );

        JsonNode manifest = mapper.readTree(entries.get("manifest.json"));
        assertThat(manifest.get("formatVersion").asString()).isEqualTo("1.0");
        assertThat(manifest.get("totalRecords").asLong()).isEqualTo(2L);
        assertThat(manifest.get("warnings").get(0).asString()).contains("1 secreto redactado");

        for (JsonNode fileNode : manifest.get("files")) {
            String path = fileNode.get("path").asString();
            String expectedSha = fileNode.get("sha256").asString();
            assertThat(BackupCrypto.sha256Hex(entries.get(path))).isEqualTo(expectedSha);
        }

        String pagesNdjson = new String(entries.get("modules/app-cms/pages.ndjson"), StandardCharsets.UTF_8);
        assertThat(pagesNdjson.lines().count()).isEqualTo(2);
    }

    @Test
    void rejectsPathTraversalInRelativePaths() {
        assertThatThrownBy(() -> BackupArchiveBuilder.sanitizeRelativePath("../etc/passwd"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BackupArchiveBuilder.sanitizeRelativePath("/absolute/path.json"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static Map<String, byte[]> readZip(byte[] zipBytes) throws Exception {
        Map<String, byte[]> out = new HashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                out.put(entry.getName(), zis.readAllBytes());
            }
        }
        return out;
    }
}
