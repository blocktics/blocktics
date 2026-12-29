-- Esquema autocontenido de module-notifications (prefijo bt_notif_)

CREATE TABLE IF NOT EXISTS bt_notif_notifications (
    id                UUID PRIMARY KEY,
    instance_id       UUID NOT NULL,
    recipient_user_id UUID NOT NULL,
    recipient_email   VARCHAR(255),
    category          VARCHAR(100) NOT NULL DEFAULT 'general',
    priority          VARCHAR(20)  NOT NULL DEFAULT 'NORMAL',
    title             VARCHAR(255) NOT NULL,
    body              TEXT         NOT NULL,
    action_url        VARCHAR(500),
    reference_type    VARCHAR(100),
    reference_id      VARCHAR(100),
    is_read           BOOLEAN      NOT NULL DEFAULT FALSE,
    read_at           TIMESTAMP,
    email_status      VARCHAR(20)  NOT NULL DEFAULT 'NOT_REQUESTED',
    email_error       VARCHAR(500),
    archived          BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by        UUID,
    updated_by        UUID,
    version           BIGINT       NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_bt_notif_recipient
    ON bt_notif_notifications (instance_id, recipient_user_id, is_read, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_bt_notif_reference
    ON bt_notif_notifications (instance_id, reference_type, reference_id);

CREATE TABLE IF NOT EXISTS bt_notif_preferences (
    id              UUID PRIMARY KEY,
    instance_id     UUID NOT NULL,
    user_id         UUID NOT NULL,
    category        VARCHAR(100) NOT NULL DEFAULT '*',
    in_app_enabled  BOOLEAN      NOT NULL DEFAULT TRUE,
    email_enabled   BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by      UUID,
    updated_by      UUID,
    version         BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_bt_notif_pref_user_cat UNIQUE (instance_id, user_id, category)
);
