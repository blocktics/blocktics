-- Personal API Tokens (M2M) para integraciones externas seguras (SHA-256, revocables, con expiración)

CREATE TABLE IF NOT EXISTS personal_api_tokens (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id  UUID                     NOT NULL,
    user_id      UUID                     NOT NULL,
    name         VARCHAR(120)             NOT NULL,
    token_prefix VARCHAR(16)              NOT NULL,
    token_hash   VARCHAR(64)              NOT NULL UNIQUE,
    scopes       VARCHAR(500)             NOT NULL DEFAULT 'read',
    expires_at   TIMESTAMP WITH TIME ZONE,
    last_used_at TIMESTAMP WITH TIME ZONE,
    revoked      BOOLEAN                  NOT NULL DEFAULT FALSE,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    created_by   UUID,
    updated_by   UUID,
    version      BIGINT                   NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_pat_user ON personal_api_tokens (instance_id, user_id, revoked);
CREATE INDEX IF NOT EXISTS idx_pat_hash ON personal_api_tokens (token_hash);
