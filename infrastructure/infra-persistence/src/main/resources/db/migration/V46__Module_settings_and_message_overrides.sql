-- =============================================================================
-- V46: Configuración en cascada de módulos (Default -> Instancia -> Sitio)
--      y Copy Overrides / i18n multi-idioma por instancia y sitio.
-- =============================================================================

CREATE TABLE IF NOT EXISTS platform_module_settings (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id   UUID         NOT NULL,
    site_id       UUID         NULL,
    module_id     VARCHAR(100) NOT NULL,
    setting_key   VARCHAR(150) NOT NULL,
    setting_value TEXT         NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version       BIGINT       NOT NULL DEFAULT 0
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_pms_instance_level
    ON platform_module_settings (instance_id, module_id, setting_key)
    WHERE site_id IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_pms_site_level
    ON platform_module_settings (instance_id, site_id, module_id, setting_key)
    WHERE site_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_pms_lookup
    ON platform_module_settings (instance_id, module_id);

CREATE TABLE IF NOT EXISTS platform_message_overrides (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id   UUID         NOT NULL,
    site_id       UUID         NULL,
    module_id     VARCHAR(100) NOT NULL,
    locale        VARCHAR(16)  NOT NULL,
    message_key   VARCHAR(200) NOT NULL,
    message_value TEXT         NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version       BIGINT       NOT NULL DEFAULT 0
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_pmo_instance_level
    ON platform_message_overrides (instance_id, module_id, locale, message_key)
    WHERE site_id IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_pmo_site_level
    ON platform_message_overrides (instance_id, site_id, module_id, locale, message_key)
    WHERE site_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_pmo_lookup
    ON platform_message_overrides (instance_id, module_id, locale);
