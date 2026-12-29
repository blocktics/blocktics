-- Passkeys (WebAuthn) para entrar al panel (ADR-0062). Solo guarda claves públicas.

CREATE TABLE user_passkeys (
    id                 UUID PRIMARY KEY,
    instance_id        UUID          NOT NULL REFERENCES instances(id) ON DELETE CASCADE,
    user_id            UUID          NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    credential_id      VARCHAR(1400) NOT NULL UNIQUE,
    public_key         BYTEA         NOT NULL,
    signature_count    BIGINT        NOT NULL DEFAULT 0,
    uv_initialized     BOOLEAN       NOT NULL DEFAULT FALSE,
    backup_eligible    BOOLEAN       NOT NULL DEFAULT FALSE,
    backup_state       BOOLEAN       NOT NULL DEFAULT FALSE,
    transports         VARCHAR(200)  NOT NULL DEFAULT '',
    attestation_object BYTEA         NOT NULL,
    client_data_json   BYTEA,
    label              VARCHAR(60)   NOT NULL,
    last_used_at       TIMESTAMP,
    created_at         TIMESTAMP     NOT NULL,
    updated_at         TIMESTAMP     NOT NULL,
    created_by         UUID,
    updated_by         UUID,
    version            BIGINT        NOT NULL DEFAULT 0
);

CREATE INDEX idx_user_passkeys_user ON user_passkeys (instance_id, user_id);
