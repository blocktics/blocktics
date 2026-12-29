-- Registra qué apps están instaladas/habilitadas por tenant (instancia).
-- Una app puede estar instalada pero deshabilitada (status = DISABLED).
-- La combinación (instance_id, app_name) es única — una app, una vez por instancia.

CREATE TABLE IF NOT EXISTS app_installations (
    id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id     UUID        NOT NULL REFERENCES instances(id) ON DELETE CASCADE,
    app_name        VARCHAR(100) NOT NULL,
    app_version     VARCHAR(50)  NOT NULL,
    status          VARCHAR(50)  NOT NULL DEFAULT 'INSTALLED',
    installed_at    TIMESTAMP    NOT NULL DEFAULT NOW(),
    enabled_at      TIMESTAMP,
    disabled_at     TIMESTAMP,
    install_config  JSONB,
    CONSTRAINT uq_app_installations_instance_app UNIQUE (instance_id, app_name)
);

CREATE INDEX idx_app_installations_instance ON app_installations(instance_id);
CREATE INDEX idx_app_installations_status   ON app_installations(instance_id, status);

COMMENT ON TABLE  app_installations                IS 'Apps instaladas por tenant. Una fila = una app en una instancia.';
COMMENT ON COLUMN app_installations.status         IS 'INSTALLED | ENABLED | DISABLED | ERROR';
COMMENT ON COLUMN app_installations.install_config IS 'Configuración específica de instalación en formato JSON.';
