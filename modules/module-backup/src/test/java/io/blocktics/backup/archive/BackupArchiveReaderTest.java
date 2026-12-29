package io.blocktics.backup.archive;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.platform.backup.BackupCategory;
import io.blocktics.platform.backup.BackupContext;
import io.blocktics.platform.backup.BackupDescriptor;
import io.blocktics.platform.backup.BackupReader;
import io.blocktics.platform.backup.BackupScope;
import io.blocktics.platform.backup.BackupWriter;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BackupArchiveReaderTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void opensVerifiesAndReadsJsonAndNdjsonPerModule() throws Exception {
        UUID instanceId = UUID.randomUUID();
        BackupContext ctx = new BackupContext(
                instanceId, null, BackupScope.INSTANCE,
                Set.of(BackupCategory.CONFIG, BackupCategory.DATA),
                false, 1024 * 1024, Instant.now(), UUID.randomUUID()
        );
        BackupArchiveBuilder builder = new BackupArchiveBuilder(mapper, UUID.randomUUID(), "1.0.0", ctx);
        BackupDescriptor desc = new BackupDescriptor("app-cms", "CMS", "1.0.0", 60,
                Set.of(BackupScope.INSTANCE), Set.of(BackupCategory.CONFIG, BackupCategory.DATA));
        BackupArchiveBuilder.ModuleWriterScope writer = builder.openModuleScope(desc);
        writer.writeJson("sites.json", List.of(Map.of("name", "Portal")));
        try (BackupWriter.NdjsonRecordWriter ndjson = writer.openNdjson("pages.ndjson")) {
            ndjson.writeRecord(Map.of("slug", "home"));
            ndjson.writeRecord(Map.of("slug", "about"));
        }
        writer.commit();

        BackupArchiveReader archive = BackupArchiveReader.openAndVerify(builder.buildZip(), mapper);
        assertThat(archive.moduleIds()).containsExactly("app-cms");
        assertThat(archive.totalRecords()).isEqualTo(2L);

        BackupReader cmsReader = archive.forModule("app-cms");
        assertThat(cmsReader.exists("sites.json")).isTrue();
        List<?> sites = cmsReader.readJson("sites.json", List.class).orElseThrow();
        assertThat(sites).hasSize(1);

        List<Map> pages = new ArrayList<>();
        long readCount = cmsReader.readNdjson("pages.ndjson", Map.class, pages::add);
        assertThat(readCount).isEqualTo(2L);
        assertThat(pages).hasSize(2);
    }

    @Test
    void rejectsZipSlipPathTraversal() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            zos.putNextEntry(new ZipEntry("../evil.txt"));
            zos.write("malicious".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        assertThatThrownBy(() -> BackupArchiveReader.openAndVerify(baos.toByteArray(), mapper))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("insegura");
    }

    @Test
    void rejectsZipBombExceedingUncompressedLimit() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            zos.putNextEntry(new ZipEntry("manifest.json"));
            zos.write("{\"formatVersion\":\"1.0\"}".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("big.bin"));
            zos.write(new byte[4096]);
            zos.closeEntry();
        }

        assertThatThrownBy(() -> BackupArchiveReader.openAndVerify(baos.toByteArray(), mapper, 100, 1024))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Zip Bomb");
    }

    @Test
    void rejectsTamperedFileChecksum() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            String manifest = """
                    {"formatVersion":"1.0","files":[{"path":"platform/settings.json","sizeBytes":2,"sha256":"0000000000000000000000000000000000000000000000000000000000000000"}]}
                    """;
            zos.putNextEntry(new ZipEntry("manifest.json"));
            zos.write(manifest.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("platform/settings.json"));
            zos.write("[]".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        assertThatThrownBy(() -> BackupArchiveReader.openAndVerify(baos.toByteArray(), mapper))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("SHA-256");
    }
}
