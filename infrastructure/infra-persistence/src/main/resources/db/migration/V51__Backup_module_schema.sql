-- =============================================================================
-- V51: Esquema del módulo de respaldos (ADR-0060)
--      Snapshots cifrados (.btbak.enc), políticas de retención y auditoría.
-- =============================================================================

CREATE TABLE IF NOT EXISTS backup_snapshots (
    id              UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id     UUID         NOT NULL,
    site_id         UUID         NULL,
    scope           VARCHAR(20)  NOT NULL,
    categories_json TEXT         NOT NULL DEFAULT '["CONFIG","DATA"]',
    modules_json    TEXT         NOT NULL DEFAULT '[]',
    include_media   BOOLEAN      NOT NULL DEFAULT FALSE,
    status          VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
    storage_key     VARCHAR(500) NULL,
    filename        VARCHAR(255) NULL,
    key_mode        VARCHAR(20)  NOT NULL DEFAULT 'INSTANCE_KEY',
    file_size_bytes BIGINT       NOT NULL DEFAULT 0,
    record_count    BIGINT       NOT NULL DEFAULT 0,
    checksum_sha256 VARCHAR(64)  NULL,
    warnings_json   TEXT         NOT NULL DEFAULT '[]',
    error_message   TEXT         NULL,
    retention_tier  VARCHAR(20)  NOT NULL DEFAULT 'MANUAL',
    completed_at    TIMESTAMPTZ  NULL,
    expires_at      TIMESTAMPTZ  NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by      UUID         NULL,
    updated_by      UUID         NULL,
    version         BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT chk_backup_snapshots_scope
        CHECK (scope IN ('INSTANCE', 'SITE')),
    CONSTRAINT chk_backup_snapshots_status
        CHECK (status IN ('PENDING', 'IN_PROGRESS', 'COMPLETED', 'FAILED', 'EXPIRED')),
    CONSTRAINT chk_backup_snapshots_key_mode
        CHECK (key_mode IN ('PASSPHRASE', 'INSTANCE_KEY')),
    CONSTRAINT chk_backup_snapshots_retention_tier
        CHECK (retention_tier IN ('MANUAL', 'DAILY', 'WEEKLY', 'MONTHLY'))
);

CREATE INDEX IF NOT EXISTS idx_backup_snapshots_instance_created
    ON backup_snapshots (instance_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_backup_snapshots_status
    ON backup_snapshots (status);

CREATE INDEX IF NOT EXISTS idx_backup_snapshots_expires
    ON backup_snapshots (expires_at)
    WHERE expires_at IS NOT NULL;

CREATE TABLE IF NOT EXISTS backup_policies (
    id              UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id     UUID         NOT NULL,
    enabled         BOOLEAN      NOT NULL DEFAULT FALSE,
    cron_expression VARCHAR(100) NOT NULL DEFAULT '0 0 3 * * *',
    include_data    BOOLEAN      NOT NULL DEFAULT TRUE,
    include_media   BOOLEAN      NOT NULL DEFAULT FALSE,
    retain_daily    INTEGER      NOT NULL DEFAULT 7,
    retain_weekly   INTEGER      NOT NULL DEFAULT 4,
    retain_monthly  INTEGER      NOT NULL DEFAULT 3,
    last_run_at     TIMESTAMPTZ  NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by      UUID         NULL,
    updated_by      UUID         NULL,
    version         BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_backup_policies_instance UNIQUE (instance_id)
);

CREATE TABLE IF NOT EXISTS backup_audit_events (
    id              UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id     UUID         NOT NULL,
    snapshot_id     UUID         NULL,
    actor_id        UUID         NULL,
    action          VARCHAR(32)  NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    details_json    TEXT         NULL,
    ip_hash         VARCHAR(64)  NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_backup_audit_action
        CHECK (action IN ('CREATE', 'DOWNLOAD', 'DELETE', 'DRY_RUN', 'RESTORE', 'POLICY_UPDATE', 'PURGE'))
);

CREATE INDEX IF NOT EXISTS idx_backup_audit_instance_created
    ON backup_audit_events (instance_id, created_at DESC);
