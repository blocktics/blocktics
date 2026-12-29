-- Registra qué handlers de SiteInitializerHandler ya se ejecutaron sobre cada instancia.
-- Garantiza idempotencia y trazabilidad tanto en /setup como en provisión headless.

CREATE TABLE IF NOT EXISTS site_initializer_executions (
    id              UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id     UUID         NOT NULL REFERENCES instances(id) ON DELETE CASCADE,
    handler_id      VARCHAR(150) NOT NULL,
    handler_version VARCHAR(50)  NOT NULL,
    blueprint_id    VARCHAR(100),
    status          VARCHAR(30)  NOT NULL DEFAULT 'SUCCESS',
    error_message   TEXT,
    executed_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_site_init_exec_instance_handler UNIQUE (instance_id, handler_id)
);

CREATE INDEX IF NOT EXISTS idx_site_init_exec_instance
    ON site_initializer_executions(instance_id);

COMMENT ON TABLE site_initializer_executions IS 'Auditoría e idempotencia de SiteInitializerHandler ejecutados por instancia.';
