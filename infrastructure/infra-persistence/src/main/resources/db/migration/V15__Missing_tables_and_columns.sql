-- V15__Missing_tables_and_columns.sql
-- Creates missing tables and adds missing columns to align DB with JPA entities.

-- ── 1. user_sessions ──────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS user_sessions (
    id                 UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    session_token      VARCHAR(255) NOT NULL UNIQUE,
    user_id            UUID         NOT NULL,
    username           VARCHAR(255) NOT NULL,
    user_agent         TEXT,
    ip_address         VARCHAR(100) NOT NULL,
    device_fingerprint VARCHAR(50),
    created_at         TIMESTAMP    NOT NULL DEFAULT NOW(),
    last_activity_at   TIMESTAMP    NOT NULL DEFAULT NOW(),
    expires_at         TIMESTAMP    NOT NULL,
    active             BOOLEAN      NOT NULL DEFAULT TRUE,
    terminated_at      TIMESTAMP,
    termination_reason VARCHAR(255)
);
CREATE INDEX IF NOT EXISTS idx_user_sessions_user       ON user_sessions(user_id);
CREATE INDEX IF NOT EXISTS idx_user_sessions_active     ON user_sessions(active) WHERE active = TRUE;
CREATE INDEX IF NOT EXISTS idx_user_sessions_expires    ON user_sessions(expires_at);

-- ── 2. login_attempts ─────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS login_attempts (
    username                VARCHAR(255) PRIMARY KEY,
    attempts                INTEGER      NOT NULL DEFAULT 0,
    last_attempt_at         TIMESTAMP    NOT NULL DEFAULT NOW(),
    lockout_until           TIMESTAMP,
    first_attempt_at        TIMESTAMP,
    total_failed_attempts   INTEGER      NOT NULL DEFAULT 0,
    last_successful_login   TIMESTAMP
);

-- ── 3. trusted_devices ────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS trusted_devices (
    id                 UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id            UUID         NOT NULL,
    device_fingerprint VARCHAR(255) NOT NULL,
    device_name        VARCHAR(255),
    user_agent         TEXT,
    ip_address         VARCHAR(100) NOT NULL,
    trusted            BOOLEAN      NOT NULL DEFAULT FALSE,
    trust_expires_at   TIMESTAMP,
    first_login_at     TIMESTAMP    NOT NULL DEFAULT NOW(),
    last_login_at      TIMESTAMP    NOT NULL DEFAULT NOW(),
    login_count        INTEGER      NOT NULL DEFAULT 0,
    risk_score         INTEGER      NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_trusted_devices_user        ON trusted_devices(user_id);
CREATE INDEX IF NOT EXISTS idx_trusted_devices_fingerprint ON trusted_devices(device_fingerprint);

-- ── 4. mfa_secrets ────────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS mfa_secrets (
    id               UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id          UUID         NOT NULL UNIQUE,
    username         VARCHAR(255) NOT NULL,
    secret_key       VARCHAR(255) NOT NULL,
    backup_codes     TEXT,
    enabled          BOOLEAN      NOT NULL DEFAULT FALSE,
    enrolled_at      TIMESTAMP,
    last_used_at     TIMESTAMP,
    failed_attempts  INTEGER      NOT NULL DEFAULT 0,
    locked_until     TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_mfa_secrets_user ON mfa_secrets(user_id);

-- ── 5. content_versions ───────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS content_versions (
    id             UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    content_id     UUID         NOT NULL REFERENCES contents(id) ON DELETE CASCADE,
    version_number INTEGER      NOT NULL,
    title          VARCHAR(500),
    body           TEXT,
    excerpt        TEXT,
    status         VARCHAR(50),
    category       VARCHAR(100),
    tags           VARCHAR(500),
    seo_title      VARCHAR(200),
    seo_description TEXT,
    created_by     UUID,
    comment        TEXT,
    created_at     TIMESTAMP    NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_content_versions_content ON content_versions(content_id);

-- ── 6. Add missing columns to pages ──────────────────────────────────────────
ALTER TABLE pages
    ADD COLUMN IF NOT EXISTS author_id  UUID,
    ADD COLUMN IF NOT EXISTS instance_id UUID,
    ADD COLUMN IF NOT EXISTS url        VARCHAR(500),
    ADD COLUMN IF NOT EXISTS layout_data TEXT,
    ADD COLUMN IF NOT EXISTS seo_data   TEXT,
    ADD COLUMN IF NOT EXISTS version    BIGINT NOT NULL DEFAULT 0;

-- Drop legacy version column if it's INTEGER (conflicts with BaseEntity BIGINT)
-- pages already has version INTEGER from V1 — replace it
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'pages' AND column_name = 'version'
          AND data_type = 'integer'
    ) THEN
        ALTER TABLE pages DROP COLUMN version;
        ALTER TABLE pages ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
    END IF;
END $$;

-- ── 7. Rebuild contents table to match entity ─────────────────────────────────
-- V1 created contents with different column set. Add all missing columns.
-- The entity uses `body` but V1 has `content` — add `body` alias.
ALTER TABLE contents
    ADD COLUMN IF NOT EXISTS author_id             UUID,
    ADD COLUMN IF NOT EXISTS instance_id           UUID,
    ADD COLUMN IF NOT EXISTS slug                  VARCHAR(500),
    ADD COLUMN IF NOT EXISTS body                  TEXT,
    ADD COLUMN IF NOT EXISTS excerpt               TEXT,
    ADD COLUMN IF NOT EXISTS category              VARCHAR(100),
    ADD COLUMN IF NOT EXISTS tags                  VARCHAR(500),
    ADD COLUMN IF NOT EXISTS featured_image_url    VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS seo_title             VARCHAR(200),
    ADD COLUMN IF NOT EXISTS seo_description       TEXT,
    ADD COLUMN IF NOT EXISTS seo_keywords          VARCHAR(500),
    ADD COLUMN IF NOT EXISTS published_at          TIMESTAMP,
    ADD COLUMN IF NOT EXISTS scheduled_publish_at  TIMESTAMP,
    ADD COLUMN IF NOT EXISTS rejection_reason      TEXT,
    ADD COLUMN IF NOT EXISTS review_notes          TEXT,
    ADD COLUMN IF NOT EXISTS archived              BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS content_version       INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS word_count            INTEGER,
    ADD COLUMN IF NOT EXISTS reading_time_minutes  INTEGER,
    ADD COLUMN IF NOT EXISTS version               BIGINT  NOT NULL DEFAULT 0;

-- Migrate old `content` column data to `body` if body is empty
UPDATE contents SET body = content WHERE body IS NULL AND content IS NOT NULL;

-- Make body NOT NULL after migration (set empty string where still null)
UPDATE contents SET body = '' WHERE body IS NULL;
ALTER TABLE contents ALTER COLUMN body SET NOT NULL;

-- Make author_id / instance_id NOT NULL requires data — set placeholder UUIDs
-- (dev only: these rows came from V1 seed which predates the auth schema)
UPDATE contents SET author_id   = '00000000-0000-0000-0000-000000000000'::UUID WHERE author_id   IS NULL;
UPDATE contents SET instance_id = (SELECT id FROM instances ORDER BY created_at LIMIT 1)         WHERE instance_id IS NULL;
ALTER TABLE contents ALTER COLUMN author_id   SET NOT NULL;
ALTER TABLE contents ALTER COLUMN instance_id SET NOT NULL;

-- Fix the version column (V1 created version INTEGER, entity needs BIGINT)
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'contents' AND column_name = 'version'
          AND data_type = 'integer'
    ) THEN
        ALTER TABLE contents DROP COLUMN version;
        ALTER TABLE contents ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_contents_author   ON contents(author_id);
CREATE INDEX IF NOT EXISTS idx_contents_instance ON contents(instance_id);
CREATE INDEX IF NOT EXISTS idx_contents_archived ON contents(archived);

-- ── 8. Fix version column type on sites and page_types ────────────────────────
-- BaseEntity maps @Version Long version → BIGINT; V1 created INTEGER.

DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'sites' AND column_name = 'version' AND data_type = 'integer'
    ) THEN
        ALTER TABLE sites DROP COLUMN version;
        ALTER TABLE sites ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
    END IF;
END $$;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'page_types' AND column_name = 'version' AND data_type = 'integer'
    ) THEN
        ALTER TABLE page_types DROP COLUMN version;
        ALTER TABLE page_types ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
    END IF;
END $$;

-- ── 9. Add missing audit columns to page_types (omitted in V1) ──────────────
ALTER TABLE page_types
    ADD COLUMN IF NOT EXISTS created_by UUID,
    ADD COLUMN IF NOT EXISTS updated_by UUID;

-- ── 10. Add missing columns to instances ─────────────────────────────────────
ALTER TABLE instances
    ADD COLUMN IF NOT EXISTS description   VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS owner_id      UUID,
    ADD COLUMN IF NOT EXISTS deactivated_at TIMESTAMP;
