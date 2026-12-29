package io.blocktics.backup.domain;

import io.blocktics.platform.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Registro de un respaldo generado o programado (ADR-0060).
 */
@Entity
@Table(name = "backup_snapshots")
public class BackupSnapshot extends BaseEntity {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_IN_PROGRESS = "IN_PROGRESS";
    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_FAILED = "FAILED";
    public static final String STATUS_EXPIRED = "EXPIRED";

    public static final String KEY_MODE_PASSPHRASE = "PASSPHRASE";
    public static final String KEY_MODE_INSTANCE_KEY = "INSTANCE_KEY";

    public static final String TIER_MANUAL = "MANUAL";
    public static final String TIER_DAILY = "DAILY";
    public static final String TIER_WEEKLY = "WEEKLY";
    public static final String TIER_MONTHLY = "MONTHLY";

    @Column(name = "instance_id", nullable = false)
    private UUID instanceId;

    @Column(name = "site_id")
    private UUID siteId;

    @Column(name = "scope", nullable = false, length = 20)
    private String scope = "INSTANCE";

    @Column(name = "categories_json", nullable = false, columnDefinition = "TEXT")
    private String categoriesJson = "[\"CONFIG\",\"DATA\"]";

    @Column(name = "modules_json", nullable = false, columnDefinition = "TEXT")
    private String modulesJson = "[]";

    @Column(name = "include_media", nullable = false)
    private boolean includeMedia = false;

    @Column(name = "status", nullable = false, length = 20)
    private String status = STATUS_PENDING;

    @Column(name = "storage_key", length = 500)
    private String storageKey;

    @Column(name = "filename", length = 255)
    private String filename;

    @Column(name = "key_mode", nullable = false, length = 20)
    private String keyMode = KEY_MODE_INSTANCE_KEY;

    @Column(name = "file_size_bytes", nullable = false)
    private long fileSizeBytes = 0L;

    @Column(name = "record_count", nullable = false)
    private long recordCount = 0L;

    @Column(name = "checksum_sha256", length = 64)
    private String checksumSha256;

    @Column(name = "warnings_json", nullable = false, columnDefinition = "TEXT")
    private String warningsJson = "[]";

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "retention_tier", nullable = false, length = 20)
    private String retentionTier = TIER_MANUAL;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }

    public UUID getSiteId() { return siteId; }
    public void setSiteId(UUID siteId) { this.siteId = siteId; }

    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }

    public String getCategoriesJson() { return categoriesJson; }
    public void setCategoriesJson(String categoriesJson) { this.categoriesJson = categoriesJson; }

    public String getModulesJson() { return modulesJson; }
    public void setModulesJson(String modulesJson) { this.modulesJson = modulesJson; }

    public boolean isIncludeMedia() { return includeMedia; }
    public void setIncludeMedia(boolean includeMedia) { this.includeMedia = includeMedia; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getStorageKey() { return storageKey; }
    public void setStorageKey(String storageKey) { this.storageKey = storageKey; }

    public String getFilename() { return filename; }
    public void setFilename(String filename) { this.filename = filename; }

    public String getKeyMode() { return keyMode; }
    public void setKeyMode(String keyMode) { this.keyMode = keyMode; }

    public long getFileSizeBytes() { return fileSizeBytes; }
    public void setFileSizeBytes(long fileSizeBytes) { this.fileSizeBytes = fileSizeBytes; }

    public long getRecordCount() { return recordCount; }
    public void setRecordCount(long recordCount) { this.recordCount = recordCount; }

    public String getChecksumSha256() { return checksumSha256; }
    public void setChecksumSha256(String checksumSha256) { this.checksumSha256 = checksumSha256; }

    public String getWarningsJson() { return warningsJson; }
    public void setWarningsJson(String warningsJson) { this.warningsJson = warningsJson; }

    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }

    public String getRetentionTier() { return retentionTier; }
    public void setRetentionTier(String retentionTier) { this.retentionTier = retentionTier; }

    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }

    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }

    public boolean isDownloadable() {
        return STATUS_COMPLETED.equals(status) && storageKey != null && !storageKey.isBlank();
    }

    public boolean isRunning() {
        return STATUS_PENDING.equals(status) || STATUS_IN_PROGRESS.equals(status);
    }

    public String getFormattedSize() {
        if (fileSizeBytes < 1024) return fileSizeBytes + " B";
        if (fileSizeBytes < 1024 * 1024) return String.format("%.1f KB", fileSizeBytes / 1024.0);
        return String.format("%.2f MB", fileSizeBytes / (1024.0 * 1024.0));
    }
}
