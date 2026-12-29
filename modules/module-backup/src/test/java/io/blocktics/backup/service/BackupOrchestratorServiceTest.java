package io.blocktics.backup.service;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.backup.config.BackupProperties;
import io.blocktics.backup.crypto.BackupCrypto;
import io.blocktics.backup.crypto.BackupKeyProvider;
import io.blocktics.backup.domain.BackupSnapshot;
import io.blocktics.backup.repository.BackupPolicyRepository;
import io.blocktics.backup.repository.BackupSnapshotRepository;
import io.blocktics.platform.backup.BackupCategory;
import io.blocktics.platform.backup.BackupContext;
import io.blocktics.platform.backup.BackupContribution;
import io.blocktics.platform.backup.BackupDescriptor;
import io.blocktics.platform.backup.BackupScope;
import io.blocktics.platform.backup.BackupWriter;
import io.blocktics.platform.storage.MediaStorage;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BackupOrchestratorServiceTest {

    @Test
    void endToEndEncryptedBackupAndVerifiedDownloadWithTenantIsolation() {
        UUID instanceId = UUID.randomUUID();
        UUID otherInstanceId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();

        Map<UUID, BackupSnapshot> db = new HashMap<>();
        BackupSnapshotRepository snapshotRepo = mock(BackupSnapshotRepository.class);
        when(snapshotRepo.save(any(BackupSnapshot.class))).thenAnswer(inv -> {
            BackupSnapshot s = inv.getArgument(0);
            if (s.getId() == null) {
                setEntityId(s, UUID.randomUUID());
            }
            db.put(s.getId(), s);
            return s;
        });
        when(snapshotRepo.findById(any(UUID.class))).thenAnswer(inv -> Optional.ofNullable(db.get(inv.getArgument(0))));
        when(snapshotRepo.findByIdAndInstanceId(any(UUID.class), any(UUID.class))).thenAnswer(inv -> {
            BackupSnapshot s = db.get(inv.getArgument(0));
            return (s != null && s.getInstanceId().equals(inv.getArgument(1))) ? Optional.of(s) : Optional.empty();
        });

        InMemoryStorage storage = new InMemoryStorage();
        BackupProperties props = new BackupProperties();
        BackupContribution sampleContributor = new BackupContribution() {
            @Override
            public BackupDescriptor descriptor() {
                return new BackupDescriptor("sample-app", "Sample", "1.0.0", 100,
                        Set.of(BackupScope.INSTANCE), Set.of(BackupCategory.CONFIG, BackupCategory.DATA));
            }

            @Override
            public void exportConfig(BackupContext ctx, BackupWriter writer) throws IOException {
                writer.writeJson("config.json", Map.of("instance", ctx.instanceId().toString()));
            }

            @Override
            public void exportData(BackupContext ctx, BackupWriter writer) throws IOException {
                try (BackupWriter.NdjsonRecordWriter ndjson = writer.openNdjson("items.ndjson")) {
                    ndjson.writeRecord(Map.of("code", "A1"));
                }
            }
        };

        BackupOrchestratorService service = new BackupOrchestratorService(
                List.of(sampleContributor),
                snapshotRepo,
                mock(BackupPolicyRepository.class),
                mock(BackupAuditService.class),
                new BackupKeyProvider(props),
                props,
                storage,
                new ObjectMapper(),
                "1.0.0"
        );

        char[] passphrase = "Passphrase-Super-Segura-2026".toCharArray();
        BackupRequestDto req = new BackupRequestDto(
                instanceId, null, BackupScope.INSTANCE,
                Set.of(BackupCategory.CONFIG, BackupCategory.DATA),
                Set.of(), false, BackupSnapshot.KEY_MODE_PASSPHRASE,
                BackupSnapshot.TIER_MANUAL, actorId, "127.0.0.1"
        );

        BackupSnapshot snapshot = service.runBackupSync(req, passphrase);

        assertThat(snapshot.getStatus()).isEqualTo(BackupSnapshot.STATUS_COMPLETED);
        assertThat(snapshot.getRecordCount()).isEqualTo(1L);
        assertThat(snapshot.getChecksumSha256()).hasSize(64);
        assertThat(snapshot.getStorageKey()).startsWith("backups/" + instanceId.toString().toLowerCase() + "/");

        // Descarga válida en la misma instancia
        BackupOrchestratorService.DownloadedBackup downloaded =
                service.downloadSnapshot(snapshot.getId(), instanceId, actorId, "127.0.0.1");
        assertThat(downloaded.sha256()).isEqualTo(snapshot.getChecksumSha256());
        byte[] decryptedZip = BackupCrypto.decrypt(downloaded.data(), "Passphrase-Super-Segura-2026".toCharArray());
        assertThat(decryptedZip.length).isGreaterThan(50);

        // Aislamiento multi-tenant: otra instancia no puede descargar
        assertThatThrownBy(() -> service.downloadSnapshot(snapshot.getId(), otherInstanceId, actorId, "127.0.0.1"))
                .isInstanceOf(IllegalArgumentException.class);

        // Detección de manipulación en almacenamiento
        byte[] corrupted = downloaded.data().clone();
        corrupted[corrupted.length - 1] ^= 0xFF;
        storage.put(snapshot.getStorageKey(), corrupted, "application/octet-stream");
        assertThatThrownBy(() -> service.downloadSnapshot(snapshot.getId(), instanceId, actorId, "127.0.0.1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("integridad");
    }

    private static void setEntityId(Object entity, UUID id) {
        try {
            Field f = entity.getClass().getSuperclass().getDeclaredField("id");
            f.setAccessible(true);
            f.set(entity, id);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static final class InMemoryStorage implements MediaStorage {
        private final Map<String, byte[]> store = new HashMap<>();

        @Override public String kind() { return "memory"; }
        @Override public void put(String key, byte[] data, String contentType) { store.put(MediaStorage.checkKey(key), data); }
        @Override public Optional<StoredObject> get(String key) {
            byte[] data = store.get(key);
            return data == null ? Optional.empty() : Optional.of(new StoredObject(data, "application/octet-stream", ""));
        }
        @Override public Optional<StoredRange> getRange(String key, long start, long end) { return Optional.empty(); }
        @Override public boolean exists(String key) { return store.containsKey(key); }
        @Override public void delete(String key) { store.remove(key); }
    }
}
