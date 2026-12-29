package io.blocktics.backup.service;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.backup.archive.BackupArchiveBuilder;
import io.blocktics.backup.config.BackupProperties;
import io.blocktics.backup.crypto.BackupCrypto;
import io.blocktics.backup.crypto.BackupKeyProvider;
import io.blocktics.backup.domain.BackupPolicy;
import io.blocktics.backup.domain.BackupSnapshot;
import io.blocktics.backup.repository.BackupPolicyRepository;
import io.blocktics.backup.repository.BackupSnapshotRepository;
import io.blocktics.platform.backup.BackupCategory;
import io.blocktics.platform.backup.BackupContext;
import io.blocktics.platform.backup.BackupContribution;
import io.blocktics.platform.backup.BackupDescriptor;
import io.blocktics.platform.backup.BackupMediaRef;
import io.blocktics.platform.backup.BackupScope;
import io.blocktics.platform.storage.MediaStorage;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Orquestador central de respaldos de BlockTics (ADR-0060).
 *
 * <p>Descubre automáticamente todos los beans {@link BackupContribution} (plataforma, apps y plugins),
 * construye el archivo determinístico {@code .btbak}, lo cifra con AES-256-GCM y lo almacena en
 * un prefijo privado de {@link MediaStorage}.</p>
 */
@Service
public class BackupOrchestratorService {

    private static final Logger log = LoggerFactory.getLogger(BackupOrchestratorService.class);
    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss'Z'").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter YEAR_FMT = DateTimeFormatter.ofPattern("yyyy").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter MONTH_FMT = DateTimeFormatter.ofPattern("MM").withZone(ZoneOffset.UTC);

    private final List<BackupContribution> contributors;
    private final BackupSnapshotRepository snapshotRepository;
    private final BackupPolicyRepository policyRepository;
    private final BackupAuditService auditService;
    private final BackupKeyProvider keyProvider;
    private final BackupProperties properties;
    private final MediaStorage mediaStorage;
    private final ObjectMapper objectMapper;
    private final String blockticsVersion;
    private final ExecutorService executor;

    public BackupOrchestratorService(
            List<BackupContribution> contributors,
            BackupSnapshotRepository snapshotRepository,
            BackupPolicyRepository policyRepository,
            BackupAuditService auditService,
            BackupKeyProvider keyProvider,
            BackupProperties properties,
            MediaStorage mediaStorage,
            ObjectMapper objectMapper,
            @Value("${blocktics.version:1.0.0}") String blockticsVersion
    ) {
        this.contributors = contributors.stream()
                .sorted(Comparator.comparingInt((BackupContribution c) -> c.descriptor().order())
                        .thenComparing(c -> c.descriptor().moduleId()))
                .toList();
        this.snapshotRepository = snapshotRepository;
        this.policyRepository = policyRepository;
        this.auditService = auditService;
        this.keyProvider = keyProvider;
        this.properties = properties;
        this.mediaStorage = mediaStorage;
        this.objectMapper = objectMapper;
        this.blockticsVersion = blockticsVersion;
        this.executor = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "blocktics-backup-worker");
            t.setDaemon(true);
            return t;
        });
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
    }

    /** Descriptores de todos los contribuidores registrados, ordenados por ejecución. */
    public List<BackupDescriptor> listContributors() {
        return contributors.stream().map(BackupContribution::descriptor).toList();
    }

    public List<BackupSnapshot> listSnapshots(UUID instanceId) {
        return snapshotRepository.findTop50ByInstanceIdOrderByCreatedAtDesc(instanceId);
    }

    public Optional<BackupSnapshot> findSnapshot(UUID snapshotId, UUID instanceId) {
        return snapshotRepository.findByIdAndInstanceId(snapshotId, instanceId);
    }

    public BackupPolicy getOrDefaultPolicy(UUID instanceId) {
        return policyRepository.findByInstanceId(instanceId).orElseGet(() -> {
            BackupPolicy p = new BackupPolicy();
            p.setInstanceId(instanceId);
            return p;
        });
    }

    @Transactional
    public BackupPolicy savePolicy(UUID instanceId, UUID actorId, boolean enabled,
                                   boolean includeData, boolean includeMedia,
                                   int retainDaily, int retainWeekly, int retainMonthly,
                                   String remoteIp) {
        if (enabled && !keyProvider.isInstanceKeyConfigured()) {
            throw new IllegalStateException(
                    "Para habilitar respaldos automáticos debe configurar BLOCKTICS_BACKUP_KEY_FILE en el servidor.");
        }
        BackupPolicy policy = policyRepository.findByInstanceId(instanceId).orElseGet(() -> {
            BackupPolicy p = new BackupPolicy();
            p.setInstanceId(instanceId);
            p.setCreatedBy(actorId);
            return p;
        });
        policy.setEnabled(enabled);
        policy.setIncludeData(includeData);
        policy.setIncludeMedia(includeMedia);
        policy.setRetainDaily(Math.max(1, Math.min(retainDaily, 90)));
        policy.setRetainWeekly(Math.max(0, Math.min(retainWeekly, 52)));
        policy.setRetainMonthly(Math.max(0, Math.min(retainMonthly, 36)));
        policy.setUpdatedBy(actorId);
        BackupPolicy saved = policyRepository.save(policy);

        auditService.record(instanceId, null, actorId, "POLICY_UPDATE", "OK",
                Map.of("enabled", enabled, "includeData", includeData, "includeMedia", includeMedia,
                        "retainDaily", saved.getRetainDaily(), "retainWeekly", saved.getRetainWeekly(),
                        "retainMonthly", saved.getRetainMonthly()), remoteIp);
        return saved;
    }

    /**
     * Crea el registro de snapshot en estado {@code PENDING} y dispara su ejecución asíncrona.
     */
    public BackupSnapshot startBackupAsync(BackupRequestDto request, char[] passphrase) {
        if (!mediaStorage.enabled()) {
            throw new IllegalStateException("El almacenamiento de respaldos (MediaStorage) no está habilitado.");
        }
        char[] secretCopy = resolveAndValidateSecret(request.keyMode(), passphrase);
        BackupSnapshot snapshot = createPendingSnapshot(request);
        UUID snapshotId = snapshot.getId();

        executor.submit(() -> executeSnapshot(snapshotId, request, secretCopy));
        return snapshot;
    }

    /**
     * Ejecuta un respaldo de forma síncrona (usado por el scheduler y tests).
     */
    public BackupSnapshot runBackupSync(BackupRequestDto request, char[] passphrase) {
        if (!mediaStorage.enabled()) {
            throw new IllegalStateException("El almacenamiento de respaldos (MediaStorage) no está habilitado.");
        }
        char[] secretCopy = resolveAndValidateSecret(request.keyMode(), passphrase);
        BackupSnapshot snapshot = createPendingSnapshot(request);
        return executeSnapshot(snapshot.getId(), request, secretCopy);
    }

    private char[] resolveAndValidateSecret(String keyMode, char[] passphrase) {
        if (BackupSnapshot.KEY_MODE_PASSPHRASE.equals(keyMode)) {
            if (passphrase == null || passphrase.length < properties.getMinPassphraseLength()) {
                throw new IllegalArgumentException(
                        "La passphrase debe tener al menos " + properties.getMinPassphraseLength() + " caracteres.");
            }
            return Arrays.copyOf(passphrase, passphrase.length);
        }
        return keyProvider.requireInstanceKey();
    }

    private BackupSnapshot createPendingSnapshot(BackupRequestDto request) {
        Set<BackupCategory> categories = request.categories() == null || request.categories().isEmpty()
                ? EnumSet.of(BackupCategory.CONFIG)
                : EnumSet.copyOf(request.categories());
        if (request.includeMedia()) {
            categories.add(BackupCategory.MEDIA);
        }

        List<BackupContribution> selected = selectContributors(request.scope(), request.moduleIds());
        BackupSnapshot snapshot = new BackupSnapshot();
        snapshot.setInstanceId(request.instanceId());
        snapshot.setSiteId(request.scope() == BackupScope.SITE ? request.siteId() : null);
        snapshot.setScope(request.scope().name());
        snapshot.setIncludeMedia(request.includeMedia());
        snapshot.setKeyMode(request.keyMode());
        snapshot.setRetentionTier(request.retentionTier() != null ? request.retentionTier() : BackupSnapshot.TIER_MANUAL);
        snapshot.setStatus(BackupSnapshot.STATUS_PENDING);
        snapshot.setCreatedBy(request.actorId());
        snapshot.setUpdatedBy(request.actorId());
        if (BackupSnapshot.TIER_MANUAL.equals(snapshot.getRetentionTier()) && properties.getManualRetentionDays() > 0) {
            snapshot.setExpiresAt(Instant.now().plus(properties.getManualRetentionDays(), ChronoUnit.DAYS));
        }
        try {
            snapshot.setCategoriesJson(objectMapper.writeValueAsString(
                    categories.stream().map(BackupCategory::name).sorted().toList()));
            snapshot.setModulesJson(objectMapper.writeValueAsString(
                    selected.stream().map(c -> c.descriptor().moduleId()).toList()));
        } catch (Exception e) {
            throw new IllegalStateException("Error serializando metadatos del respaldo", e);
        }
        return snapshotRepository.save(snapshot);
    }

    BackupSnapshot executeSnapshot(UUID snapshotId, BackupRequestDto request, char[] secret) {
        BackupSnapshot snapshot = snapshotRepository.findById(snapshotId).orElseThrow();
        try {
            snapshot.setStatus(BackupSnapshot.STATUS_IN_PROGRESS);
            // save devuelve la copia con la versión nueva: seguir con la anterior hace fallar el siguiente guardado
            snapshot = snapshotRepository.save(snapshot);

            Instant now = Instant.now();
            Set<BackupCategory> categories = request.categories() == null || request.categories().isEmpty()
                    ? EnumSet.of(BackupCategory.CONFIG)
                    : EnumSet.copyOf(request.categories());
            if (request.includeMedia()) {
                categories.add(BackupCategory.MEDIA);
            }

            BackupContext ctx = new BackupContext(
                    request.instanceId(),
                    request.scope() == BackupScope.SITE ? request.siteId() : null,
                    request.scope(),
                    categories,
                    request.includeMedia(),
                    properties.getMaxMediaBytes(),
                    now,
                    request.actorId()
            );

            List<BackupContribution> selected = selectContributors(request.scope(), request.moduleIds());
            BackupArchiveBuilder builder = new BackupArchiveBuilder(objectMapper, snapshotId, blockticsVersion, ctx);

            Set<String> seenMediaKeys = new LinkedHashSet<>();
            long mediaBytesAccumulated = 0L;

            for (BackupContribution contribution : selected) {
                BackupDescriptor desc = contribution.descriptor();
                BackupArchiveBuilder.ModuleWriterScope writer = builder.openModuleScope(desc);
                try {
                    if (ctx.includes(BackupCategory.CONFIG) && desc.supportsCategory(BackupCategory.CONFIG)) {
                        contribution.exportConfig(ctx, writer);
                    }
                    if (ctx.includes(BackupCategory.DATA) && desc.supportsCategory(BackupCategory.DATA)) {
                        contribution.exportData(ctx, writer);
                    }
                    if (ctx.includeMedia() && desc.supportsCategory(BackupCategory.MEDIA)) {
                        for (BackupMediaRef ref : contribution.exportMediaRefs(ctx)) {
                            if (ref == null || ref.storageKey() == null || !seenMediaKeys.add(ref.storageKey())) {
                                continue;
                            }
                            Optional<MediaStorage.StoredObject> stored = mediaStorage.get(ref.storageKey());
                            if (stored.isEmpty()) {
                                writer.addWarning("Archivo multimedia no encontrado en almacenamiento: " + ref.storageKey());
                                continue;
                            }
                            byte[] data = stored.get().data();
                            if (mediaBytesAccumulated + data.length > ctx.maxMediaBytes()) {
                                writer.addWarning("Se alcanzó el límite de tamaño de medios (" +
                                        (ctx.maxMediaBytes() / (1024 * 1024)) + " MB); archivos restantes omitidos.");
                                break;
                            }
                            builder.addMediaEntry(ref.storageKey(), data);
                            mediaBytesAccumulated += data.length;
                        }
                    }
                    writer.commit();
                } catch (Exception moduleError) {
                    log.error("Error exportando módulo '{}' en snapshot {}: {}",
                            desc.moduleId(), snapshotId, moduleError.getMessage(), moduleError);
                    throw moduleError;
                }
            }

            byte[] zipBytes = builder.buildZip();
            BackupCrypto.KeyMode cryptoMode = BackupSnapshot.KEY_MODE_PASSPHRASE.equals(request.keyMode())
                    ? BackupCrypto.KeyMode.PASSPHRASE
                    : BackupCrypto.KeyMode.INSTANCE_KEY;
            byte[] encryptedBytes = BackupCrypto.encrypt(zipBytes, secret, cryptoMode);
            String sha256 = BackupCrypto.sha256Hex(encryptedBytes);

            String storageKey = buildStorageKey(request.instanceId(), snapshotId, now);
            mediaStorage.put(storageKey, encryptedBytes, "application/octet-stream");

            String scopeSlug = request.scope().name().toLowerCase(Locale.ROOT);
            String filename = "blocktics-backup-" + scopeSlug + "-" + FILE_TS.format(now) + ".btbak.enc";

            snapshot.setStatus(BackupSnapshot.STATUS_COMPLETED);
            snapshot.setStorageKey(storageKey);
            snapshot.setFilename(filename);
            snapshot.setFileSizeBytes(encryptedBytes.length);
            snapshot.setRecordCount(builder.totalRecords());
            snapshot.setChecksumSha256(sha256);
            snapshot.setWarningsJson(objectMapper.writeValueAsString(builder.warnings()));
            snapshot.setCompletedAt(Instant.now());
            snapshot.setErrorMessage(null);
            snapshot = snapshotRepository.save(snapshot);

            Map<String, Object> auditDetails = new LinkedHashMap<>();
            auditDetails.put("scope", request.scope().name());
            auditDetails.put("modules", selected.size());
            auditDetails.put("records", builder.totalRecords());
            auditDetails.put("sizeBytes", encryptedBytes.length);
            auditDetails.put("checksum", sha256);
            auditService.record(request.instanceId(), snapshotId, request.actorId(),
                    "CREATE", "OK", auditDetails, request.remoteIp());

            log.info("Respaldo completado: snapshot={}, instance={}, size={}B, records={}",
                    snapshotId, request.instanceId(), encryptedBytes.length, builder.totalRecords());
            return snapshot;
        } catch (Exception e) {
            snapshot.setStatus(BackupSnapshot.STATUS_FAILED);
            snapshot.setErrorMessage(truncateError(e.getMessage()));
            snapshot.setCompletedAt(Instant.now());
            snapshotRepository.save(snapshot);

            auditService.record(request.instanceId(), snapshotId, request.actorId(),
                    "CREATE", "FAILED", Map.of("error", truncateError(e.getMessage())), request.remoteIp());
            log.error("Respaldo fallido: snapshot={}, instance={}: {}",
                    snapshotId, request.instanceId(), e.getMessage());
            return snapshot;
        } finally {
            if (secret != null) {
                Arrays.fill(secret, '\0');
            }
        }
    }

    /**
     * Descarga el archivo cifrado {@code .btbak.enc} verificando aislamiento de instancia e integridad SHA-256.
     */
    public DownloadedBackup downloadSnapshot(UUID snapshotId, UUID instanceId, UUID actorId, String remoteIp) {
        BackupSnapshot snapshot = snapshotRepository.findByIdAndInstanceId(snapshotId, instanceId)
                .orElseThrow(() -> new IllegalArgumentException("Respaldo no encontrado en esta instancia."));
        if (!snapshot.isDownloadable()) {
            throw new IllegalStateException("El respaldo aún no está disponible para descarga.");
        }
        MediaStorage.StoredObject stored = mediaStorage.get(snapshot.getStorageKey())
                .orElseThrow(() -> new IllegalStateException("El archivo del respaldo no existe en el almacenamiento."));

        byte[] data = stored.data();
        String actualSha256 = BackupCrypto.sha256Hex(data);
        if (snapshot.getChecksumSha256() != null && !snapshot.getChecksumSha256().equalsIgnoreCase(actualSha256)) {
            auditService.record(instanceId, snapshotId, actorId, "DOWNLOAD", "INTEGRITY_ERROR",
                    Map.of("expected", snapshot.getChecksumSha256(), "actual", actualSha256), remoteIp);
            throw new IllegalStateException("Error de integridad: el checksum del respaldo no coincide.");
        }

        auditService.record(instanceId, snapshotId, actorId, "DOWNLOAD", "OK",
                Map.of("filename", snapshot.getFilename(), "sizeBytes", data.length), remoteIp);
        return new DownloadedBackup(snapshot.getFilename(), data, actualSha256);
    }

    @Transactional
    public void deleteSnapshot(UUID snapshotId, UUID instanceId, UUID actorId, String remoteIp) {
        BackupSnapshot snapshot = snapshotRepository.findByIdAndInstanceId(snapshotId, instanceId)
                .orElseThrow(() -> new IllegalArgumentException("Respaldo no encontrado en esta instancia."));
        if (snapshot.getStorageKey() != null && !snapshot.getStorageKey().isBlank()) {
            mediaStorage.delete(snapshot.getStorageKey());
        }
        snapshotRepository.delete(snapshot);
        auditService.record(instanceId, snapshotId, actorId, "DELETE", "OK",
                Map.of("filename", snapshot.getFilename() != null ? snapshot.getFilename() : ""), remoteIp);
    }

    public int purgeExpiredSnapshots() {
        List<BackupSnapshot> expired = snapshotRepository.findByStatusAndExpiresAtBefore(
                BackupSnapshot.STATUS_COMPLETED, Instant.now());
        int purged = 0;
        for (BackupSnapshot snapshot : expired) {
            if (snapshot.getStorageKey() != null && !snapshot.getStorageKey().isBlank()) {
                mediaStorage.delete(snapshot.getStorageKey());
            }
            snapshot.setStatus(BackupSnapshot.STATUS_EXPIRED);
            snapshot.setStorageKey(null);
            snapshotRepository.save(snapshot);
            auditService.record(snapshot.getInstanceId(), snapshot.getId(), null,
                    "PURGE", "OK", Map.of("reason", "expired"), null);
            purged++;
        }
        return purged;
    }

    public void enforceTierRetention(UUID instanceId, String tier, int maxKeep) {
        List<BackupSnapshot> snapshots = snapshotRepository
                .findByInstanceIdAndRetentionTierAndStatusOrderByCreatedAtDesc(
                        instanceId, tier, BackupSnapshot.STATUS_COMPLETED);
        for (int i = maxKeep; i < snapshots.size(); i++) {
            BackupSnapshot old = snapshots.get(i);
            if (old.getStorageKey() != null && !old.getStorageKey().isBlank()) {
                mediaStorage.delete(old.getStorageKey());
            }
            old.setStatus(BackupSnapshot.STATUS_EXPIRED);
            old.setStorageKey(null);
            snapshotRepository.save(old);
            auditService.record(instanceId, old.getId(), null,
                    "PURGE", "OK", Map.of("reason", "retention_tier", "tier", tier), null);
        }
    }

    private List<BackupContribution> selectContributors(BackupScope scope, Set<String> moduleIds) {
        boolean filterByModule = moduleIds != null && !moduleIds.isEmpty();
        return contributors.stream()
                .filter(c -> c.descriptor().supportsScope(scope))
                .filter(c -> !filterByModule || moduleIds.contains(c.descriptor().moduleId()))
                .toList();
    }

    private String buildStorageKey(UUID instanceId, UUID snapshotId, Instant timestamp) {
        String prefix = properties.getStoragePrefix();
        if (prefix == null || prefix.isBlank()) {
            prefix = "backups";
        }
        String key = prefix.toLowerCase(Locale.ROOT) + "/"
                + instanceId.toString().toLowerCase(Locale.ROOT) + "/"
                + YEAR_FMT.format(timestamp) + "/"
                + MONTH_FMT.format(timestamp) + "/"
                + snapshotId.toString().toLowerCase(Locale.ROOT) + ".btbak.enc";
        return MediaStorage.checkKey(key);
    }

    private static String truncateError(String msg) {
        if (msg == null) return "Error desconocido";
        return msg.length() > 500 ? msg.substring(0, 500) : msg;
    }

    public record DownloadedBackup(String filename, byte[] data, String sha256) {}
}
