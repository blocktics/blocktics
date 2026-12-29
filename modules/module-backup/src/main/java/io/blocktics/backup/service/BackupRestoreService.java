package io.blocktics.backup.service;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.backup.archive.BackupArchiveReader;
import io.blocktics.backup.crypto.BackupCrypto;
import io.blocktics.backup.crypto.BackupKeyProvider;
import io.blocktics.backup.domain.BackupSnapshot;
import io.blocktics.platform.backup.BackupCategory;
import io.blocktics.platform.backup.BackupContribution;
import io.blocktics.platform.backup.BackupReader;
import io.blocktics.platform.backup.BackupScope;
import io.blocktics.platform.backup.RestoreContext;
import io.blocktics.platform.backup.RestoreIdMap;
import io.blocktics.platform.backup.RestoreReport;
import io.blocktics.platform.backup.RestoreTables;
import io.blocktics.platform.event.AccessChangedEvent;
import io.blocktics.platform.event.DynamicPermissionsChangedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Servicio de simulación ({@code dry-run}) y restauración guiada de respaldos {@code .btbak.enc}
 * (Fase 2 de ADR-0060).
 */
@Service
public class BackupRestoreService {

    private static final Logger log = LoggerFactory.getLogger(BackupRestoreService.class);
    private static final int STAGING_TTL_MINUTES = 15;
    private static final int MAX_STAGED_ENTRIES = 10;

    private final List<BackupContribution> contributors;
    private final BackupOrchestratorService orchestrator;
    private final BackupAuditService auditService;
    private final BackupKeyProvider keyProvider;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final ApplicationEventPublisher events;

    private final ConcurrentHashMap<String, StagedRestore> staged = new ConcurrentHashMap<>();

    public BackupRestoreService(
            List<BackupContribution> contributors,
            BackupOrchestratorService orchestrator,
            BackupAuditService auditService,
            BackupKeyProvider keyProvider,
            ObjectMapper objectMapper,
            TransactionTemplate transactionTemplate,
            ApplicationEventPublisher events
    ) {
        this.contributors = contributors.stream()
                // platform-core al final: sus ajustes por sitio necesitan que los sitios ya existan
                .sorted(Comparator.comparing((BackupContribution c) -> "platform-core".equals(c.descriptor().moduleId()))
                        .thenComparingInt(c -> c.descriptor().order())
                        .thenComparing(c -> c.descriptor().moduleId()))
                .toList();
        this.orchestrator = orchestrator;
        this.auditService = auditService;
        this.keyProvider = keyProvider;
        this.objectMapper = objectMapper;
        this.transactionTemplate = transactionTemplate;
        this.events = events;
    }

    /**
     * Descifra, verifica integridad (GCM + Zip Slip/Bomb + SHA-256) y ejecuta un {@code dry-run}
     * sin modificar la base de datos. Deja el paquete verificado en memoria con un token de un solo uso (15 min).
     */
    public RestoreSummaryDto stageAndDryRun(
            UUID instanceId,
            UUID siteId,
            byte[] encryptedArchive,
            char[] passphrase,
            boolean includeData,
            UUID actorId,
            String remoteIp
    ) throws IOException {
        purgeExpiredStaged();
        if (encryptedArchive == null || encryptedArchive.length == 0) {
            throw new IllegalArgumentException("Debe seleccionar un archivo de respaldo (.btbak.enc).");
        }

        String archiveSha256 = BackupCrypto.sha256Hex(encryptedArchive);
        byte[] decryptedZip = decryptArchive(encryptedArchive, passphrase);
        BackupArchiveReader reader = BackupArchiveReader.openAndVerify(decryptedZip, objectMapper);

        RestoreContext ctx = restoreContext(instanceId, siteId, true, actorId, reader);
        List<RestoreReport> reports = runContributors(ctx, reader, includeData);

        String token = null;
        boolean hasErrors = reports.stream().anyMatch(r -> !r.errors().isEmpty());
        if (!hasErrors) {
            if (staged.size() >= MAX_STAGED_ENTRIES) {
                staged.clear();
            }
            token = UUID.randomUUID().toString();
            staged.put(token, new StagedRestore(
                    instanceId, siteId, actorId, includeData, archiveSha256,
                    decryptedZip, Instant.now().plus(STAGING_TTL_MINUTES, ChronoUnit.MINUTES)
            ));
        }

        auditService.record(instanceId, null, actorId, "DRY_RUN", hasErrors ? "WITH_ERRORS" : "OK",
                Map.of("archiveSha256", archiveSha256, "modules", reports.size(), "includeData", includeData),
                remoteIp);

        return new RestoreSummaryDto(
                true,
                token,
                reader.sourceScope(),
                reader.sourceInstanceId(),
                reader.createdAt(),
                archiveSha256,
                null,
                reader.manifestWarnings(),
                reports
        );
    }

    /**
     * Aplica la restauración previamente validada por {@code dry-run}.
     * Opcionalmente crea un snapshot de seguridad automático antes de aplicar cambios.
     */
    public RestoreSummaryDto executeStagedRestore(
            String stagingToken,
            UUID instanceId,
            UUID actorId,
            boolean createSafetySnapshot,
            char[] safetyPassphrase,
            String remoteIp
    ) throws IOException {
        purgeExpiredStaged();
        if (stagingToken == null || stagingToken.isBlank()) {
            throw new IllegalArgumentException("Token de simulación inválido o ausente. Ejecute primero un dry-run.");
        }
        StagedRestore entry = staged.remove(stagingToken);
        if (entry == null || entry.expiresAt().isBefore(Instant.now())) {
            throw new IllegalStateException("La simulación ha expirado. Vuelva a cargar el respaldo y ejecute dry-run.");
        }
        if (!entry.instanceId().equals(instanceId) || (entry.actorId() != null && !entry.actorId().equals(actorId))) {
            throw new IllegalArgumentException("La simulación no corresponde a la instancia o usuario actual.");
        }

        UUID safetySnapshotId = null;
        if (createSafetySnapshot) {
            safetySnapshotId = createPreRestoreSafetySnapshot(instanceId, entry.siteId(), actorId, safetyPassphrase, remoteIp);
        }

        BackupArchiveReader reader = BackupArchiveReader.openAndVerify(entry.decryptedZip(), objectMapper);
        RestoreContext ctx = restoreContext(instanceId, entry.siteId(), false, actorId, reader);

        List<RestoreReport> reports = transactionTemplate.execute(status -> {
            try {
                List<RestoreReport> res = runContributors(ctx, reader, entry.includeData());
                boolean hasErrors = res.stream().anyMatch(r -> !r.errors().isEmpty());
                if (hasErrors) {
                    status.setRollbackOnly();
                }
                return res;
            } catch (IOException e) {
                status.setRollbackOnly();
                throw new IllegalStateException("Error durante la restauración transaccional: " + e.getMessage(), e);
            }
        });

        if (reports != null && reports.stream().allMatch(r -> r.errors().isEmpty())) {
            // Ya confirmado: los permisos de objetos y flujos y los accesos en caché se vuelven a leer
            events.publishEvent(new DynamicPermissionsChangedEvent(instanceId));
            events.publishEvent(new AccessChangedEvent(null, null));
        }

        List<RestoreReport> finalReports = reports != null ? reports : List.of();
        boolean hasErrors = finalReports.stream().anyMatch(r -> !r.errors().isEmpty());

        auditService.record(instanceId, safetySnapshotId, actorId, "RESTORE", hasErrors ? "ROLLED_BACK" : "OK",
                Map.of("archiveSha256", entry.archiveSha256(),
                        "modules", finalReports.size(),
                        "safetySnapshotId", safetySnapshotId != null ? safetySnapshotId.toString() : "none"),
                remoteIp);

        log.info("Restauración finalizada: instance={}, status={}, safetySnapshot={}",
                instanceId, hasErrors ? "ROLLED_BACK" : "OK", safetySnapshotId);

        return new RestoreSummaryDto(
                false,
                null,
                reader.sourceScope(),
                reader.sourceInstanceId(),
                reader.createdAt(),
                entry.archiveSha256(),
                safetySnapshotId,
                reader.manifestWarnings(),
                finalReports
        );
    }

    private UUID createPreRestoreSafetySnapshot(
            UUID instanceId, UUID siteId, UUID actorId, char[] safetyPassphrase, String remoteIp) {
        String keyMode;
        char[] secret;
        if (keyProvider.isInstanceKeyConfigured()) {
            keyMode = BackupSnapshot.KEY_MODE_INSTANCE_KEY;
            secret = null;
        } else if (safetyPassphrase != null && safetyPassphrase.length >= 12) {
            keyMode = BackupSnapshot.KEY_MODE_PASSPHRASE;
            secret = safetyPassphrase;
        } else {
            throw new IllegalStateException(
                    "Para crear el snapshot de seguridad previo, configure BLOCKTICS_BACKUP_KEY_FILE o indique una passphrase de al menos 12 caracteres.");
        }

        BackupRequestDto req = new BackupRequestDto(
                instanceId,
                siteId,
                siteId != null ? BackupScope.SITE : BackupScope.INSTANCE,
                EnumSet.of(BackupCategory.CONFIG, BackupCategory.DATA),
                Set.of(),
                false,
                keyMode,
                BackupSnapshot.TIER_MANUAL,
                actorId,
                remoteIp
        );
        BackupSnapshot snap = orchestrator.runBackupSync(req, secret);
        if (!BackupSnapshot.STATUS_COMPLETED.equals(snap.getStatus())) {
            throw new IllegalStateException("No se pudo crear el snapshot de seguridad previo: " + snap.getErrorMessage());
        }
        return snap.getId();
    }

    private byte[] decryptArchive(byte[] encryptedArchive, char[] passphrase) {
        BackupCrypto.KeyMode mode = BackupCrypto.readKeyMode(encryptedArchive);
        char[] secret = null;
        try {
            if (mode == BackupCrypto.KeyMode.INSTANCE_KEY) {
                secret = (passphrase != null && passphrase.length > 0)
                        ? Arrays.copyOf(passphrase, passphrase.length)
                        : keyProvider.requireInstanceKey();
            } else {
                if (passphrase == null || passphrase.length == 0) {
                    throw new IllegalArgumentException("Este respaldo está cifrado con passphrase. Ingrésela para continuar.");
                }
                secret = Arrays.copyOf(passphrase, passphrase.length);
            }
            return BackupCrypto.decrypt(encryptedArchive, secret);
        } finally {
            if (secret != null) {
                Arrays.fill(secret, '\0');
            }
        }
    }

    private static RestoreContext restoreContext(
            UUID instanceId, UUID siteId, boolean dryRun, UUID actorId, BackupArchiveReader reader) {
        RestoreIdMap ids = new RestoreIdMap();
        ids.put("instances", RestoreTables.uuid(reader.sourceInstanceId()), instanceId);
        return new RestoreContext(instanceId, siteId, dryRun, actorId, ids);
    }

    /** Primero la configuración de todos los módulos y después los registros, que se refieren a ella. */
    private List<RestoreReport> runContributors(RestoreContext ctx, BackupArchiveReader archiveReader, boolean includeData)
            throws IOException {
        List<BackupContribution> present = contributors.stream()
                .filter(c -> archiveReader.moduleIds().contains(c.descriptor().moduleId())).toList();
        Map<String, RestoreReport> configReports = new HashMap<>();
        for (BackupContribution contribution : present) {
            String moduleId = contribution.descriptor().moduleId();
            configReports.put(moduleId, run(moduleId, () -> contribution.restoreConfig(ctx, archiveReader.forModule(moduleId))));
        }
        List<RestoreReport> results = new ArrayList<>();
        for (BackupContribution contribution : present) {
            String moduleId = contribution.descriptor().moduleId();
            RestoreReport dataReport = includeData
                    ? run(moduleId, () -> contribution.restoreData(ctx, archiveReader.forModule(moduleId)))
                    : RestoreReport.unsupported(moduleId);
            results.add(mergeReports(moduleId, configReports.get(moduleId), dataReport));
        }
        return results;
    }

    private interface RestoreStep {
        RestoreReport run() throws IOException;
    }

    private static RestoreReport run(String moduleId, RestoreStep step) throws IOException {
        try {
            return step.run();
        } catch (DataAccessException e) {
            // El mensaje de la base puede incluir datos personales: ni al panel ni al log
            log.error("Error de base de datos restaurando {}: {}", moduleId, e.getClass().getSimpleName());
            throw new IllegalStateException("La base de datos rechazó los datos de " + moduleId + ". No se aplicó ningún cambio.");
        }
    }

    private static RestoreReport mergeReports(String moduleId, RestoreReport a, RestoreReport b) {
        boolean supported = (a != null && a.supported()) || (b != null && b.supported());
        long created = (a != null ? a.created() : 0) + (b != null ? b.created() : 0);
        long updated = (a != null ? a.updated() : 0) + (b != null ? b.updated() : 0);
        long skipped = (a != null ? a.skipped() : 0) + (b != null ? b.skipped() : 0);
        List<String> warnings = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        if (a != null) {
            warnings.addAll(a.warnings());
            errors.addAll(a.errors());
        }
        if (b != null) {
            warnings.addAll(b.warnings());
            errors.addAll(b.errors());
        }
        return new RestoreReport(moduleId, supported, created, updated, skipped, warnings, errors);
    }

    private void purgeExpiredStaged() {
        Instant now = Instant.now();
        staged.entrySet().removeIf(e -> e.getValue().expiresAt().isBefore(now));
    }

    private record StagedRestore(
            UUID instanceId,
            UUID siteId,
            UUID actorId,
            boolean includeData,
            String archiveSha256,
            byte[] decryptedZip,
            Instant expiresAt
    ) {}
}
