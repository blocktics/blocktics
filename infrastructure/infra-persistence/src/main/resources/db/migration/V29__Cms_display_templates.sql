-- Plantillas de Visualización (ADT — Application Display Templates) para widgets de página CMS.
-- Permite personalizar el HTML/Tailwind/Alpine.js de cada widget sin tocar código Java.

CREATE TABLE IF NOT EXISTS cms_display_templates (
    id            UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id   UUID         NOT NULL REFERENCES instances(id) ON DELETE CASCADE,
    site_id       UUID         REFERENCES sites(id) ON DELETE CASCADE,
    widget_code   VARCHAR(100) NOT NULL,
    code          VARCHAR(100) NOT NULL,
    name          VARCHAR(255) NOT NULL,
    description   TEXT,
    template_body TEXT         NOT NULL,
    is_default    BOOLEAN      NOT NULL DEFAULT FALSE,
    is_active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    created_by    UUID,
    updated_by    UUID,
    version       BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_cms_display_templates_instance_code UNIQUE (instance_id, code)
);

CREATE INDEX IF NOT EXISTS idx_cms_display_templates_instance_widget
    ON cms_display_templates(instance_id, widget_code);

CREATE INDEX IF NOT EXISTS idx_cms_display_templates_site
    ON cms_display_templates(site_id);

COMMENT ON TABLE cms_display_templates IS 'Plantillas ADT (Application Display Templates) para personalizar visualización y comportamiento de widgets CMS.';
