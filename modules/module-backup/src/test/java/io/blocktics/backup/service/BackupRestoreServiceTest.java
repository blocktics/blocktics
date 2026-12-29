package io.blocktics.backup.service;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.backup.archive.BackupArchiveBuilder;
import io.blocktics.backup.config.BackupProperties;
import io.blocktics.backup.crypto.BackupCrypto;
import io.blocktics.backup.crypto.BackupKeyProvider;
import io.blocktics.backup.domain.BackupSnapshot;
import io.blocktics.platform.backup.BackupCategory;
import io.blocktics.platform.backup.BackupContext;
import io.blocktics.platform.backup.BackupContribution;
import io.blocktics.platform.backup.BackupDescriptor;
import io.blocktics.platform.backup.BackupReader;
import io.blocktics.platform.backup.BackupScope;
import io.blocktics.platform.backup.BackupWriter;
import io.blocktics.platform.backup.RestoreContext;
import io.blocktics.platform.backup.RestoreReport;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.lang.reflect.Field;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BackupRestoreServiceTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void dryRunStagesAndApplyExecutesOnceWithSafetySnapshotAndTenantCheck() throws Exception {
        UUID instanceId = UUID.randomUUID();
        UUID otherInstanceId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        AtomicInteger appliedCount = new AtomicInteger(0);

        BackupContribution contributor = new BackupContribution() {
            @Override
            public BackupDescriptor descriptor() {
                return new BackupDescriptor("platform-core", "Core", "1.0.0", 10,
                        Set.of(BackupScope.INSTANCE), Set.of(BackupCategory.CONFIG));
            }

            @Override
            public void exportConfig(BackupContext ctx, BackupWriter writer) throws IOException {
                writer.writeJson("module-settings.json", List.of(Map.of("key", "site.title", "value", "Demo")));
            }

            @Override
            public RestoreReport restoreConfig(RestoreContext ctx, BackupReader reader) throws IOException {
                List<?> rows = reader.readJson("module-settings.json", List.class).orElse(List.of());
                if (!ctx.dryRun()) {
                    appliedCount.addAndGet(rows.size());
                }
                return new RestoreReport("platform-core", true, rows.size(), 0, 0, List.of(), List.of());
            }
        };

        // Construir .btbak.enc válido
        BackupContext exportCtx = new BackupContext(instanceId, null, BackupScope.INSTANCE,
                Set.of(BackupCategory.CONFIG), false, 1024, Instant.now(), actorId);
        BackupArchiveBuilder builder = new BackupArchiveBuilder(mapper, UUID.randomUUID(), "1.0.0", exportCtx);
        BackupArchiveBuilder.ModuleWriterScope writer = builder.openModuleScope(contributor.descriptor());
        contributor.exportConfig(exportCtx, writer);
        writer.commit();
        byte[] encrypted = BackupCrypto.encrypt(builder.buildZip(), "Mi-Passphrase-Restore-2026".toCharArray(), BackupCrypto.KeyMode.PASSPHRASE);

        // Mock orchestrator para safety snapshot
        BackupOrchestratorService orchestrator = mock(BackupOrchestratorService.class);
        UUID safetyId = UUID.randomUUID();
        BackupSnapshot safetySnap = new BackupSnapshot();
        setEntityId(safetySnap, safetyId);
        safetySnap.setStatus(BackupSnapshot.STATUS_COMPLETED);
        when(orchestrator.runBackupSync(any(), any())).thenReturn(safetySnap);

        TransactionTemplate txTemplate = new TransactionTemplate() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                return action.doInTransaction(mock(TransactionStatus.class));
            }
        };

        BackupProperties props = new BackupProperties();
        props.setKey("llave-instancia-de-prueba-segura");
        BackupRestoreService restoreService = new BackupRestoreService(
                List.of(contributor),
                orchestrator,
                mock(BackupAuditService.class),
                new BackupKeyProvider(props),
                mapper,
                txTemplate,
                event -> { }
        );

        // 1. Dry-run no debe aplicar cambios
        RestoreSummaryDto dryRun = restoreService.stageAndDryRun(
                instanceId, null, encrypted, "Mi-Passphrase-Restore-2026".toCharArray(),
                false, actorId, "127.0.0.1");
        assertThat(dryRun.dryRun()).isTrue();
        assertThat(dryRun.stagingToken()).isNotBlank();
        assertThat(dryRun.totalCreated()).isEqualTo(1L);
        assertThat(appliedCount.get()).isEqualTo(0);

        // 2. Otra instancia no puede usar el token de dry-run
        assertThatThrownBy(() -> restoreService.executeStagedRestore(
                dryRun.stagingToken(), otherInstanceId, actorId, true, null, "127.0.0.1"))
                .isInstanceOf(IllegalArgumentException.class);

        // 3. Re-ejecutar dry-run porque el token fue consumido (single-use)
        RestoreSummaryDto dryRun2 = restoreService.stageAndDryRun(
                instanceId, null, encrypted, "Mi-Passphrase-Restore-2026".toCharArray(),
                false, actorId, "127.0.0.1");

        RestoreSummaryDto applied = restoreService.executeStagedRestore(
                dryRun2.stagingToken(), instanceId, actorId, true, null, "127.0.0.1");
        assertThat(applied.dryRun()).isFalse();
        assertThat(applied.safetySnapshotId()).isEqualTo(safetyId);
        assertThat(appliedCount.get()).isEqualTo(1);

        // 4. Reutilizar el token debe fallar
        assertThatThrownBy(() -> restoreService.executeStagedRestore(
                dryRun2.stagingToken(), instanceId, actorId, false, null, "127.0.0.1"))
                .isInstanceOf(IllegalStateException.class);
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
}
