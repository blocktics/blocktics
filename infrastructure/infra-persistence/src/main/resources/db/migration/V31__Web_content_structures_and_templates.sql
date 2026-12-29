-- V31__Web_content_structures_and_templates.sql
-- Estructuras de Contenido Web (JSON drag & drop) y Plantillas de Visualización de Contenidos (N:1 con Estructura).

-- 1. Alinear content_structures con BaseEntity (@Version BIGINT) y soportar código único global (site_id IS NULL)
ALTER TABLE content_structures
    ALTER COLUMN version TYPE BIGINT,
    ALTER COLUMN version SET DEFAULT 0;

CREATE UNIQUE INDEX IF NOT EXISTS idx_content_structures_instance_code_global
    ON content_structures(instance_id, code)
    WHERE site_id IS NULL;

-- 2. Tabla de Plantillas de Contenido Web (una plantilla pertenece a exactamente una estructura;
--    una estructura puede tener múltiples plantillas)
CREATE TABLE IF NOT EXISTS content_templates (
    id            UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id   UUID         NOT NULL REFERENCES instances(id) ON DELETE CASCADE,
    site_id       UUID         REFERENCES sites(id) ON DELETE CASCADE,
    structure_id  UUID         NOT NULL REFERENCES content_structures(id) ON DELETE RESTRICT,
    name          VARCHAR(255) NOT NULL,
    code          VARCHAR(100) NOT NULL,
    description   TEXT,
    template_body TEXT         NOT NULL,
    is_default    BOOLEAN      NOT NULL DEFAULT FALSE,
    is_active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    created_by    UUID,
    updated_by    UUID,
    version       BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_content_templates_instance_code UNIQUE (instance_id, code)
);

CREATE INDEX IF NOT EXISTS idx_content_templates_instance_structure
    ON content_templates(instance_id, structure_id);

CREATE INDEX IF NOT EXISTS idx_content_templates_structure
    ON content_templates(structure_id);

CREATE INDEX IF NOT EXISTS idx_content_templates_site
    ON content_templates(site_id);

COMMENT ON TABLE content_templates IS 'Plantillas de visualización de contenidos web asociadas 1:N con content_structures.';

-- 3. Asociar contents con su plantilla de visualización (structure_id y data JSONB ya existen desde V1)
ALTER TABLE contents
    ADD COLUMN IF NOT EXISTS template_id UUID REFERENCES content_templates(id) ON DELETE SET NULL;

CREATE INDEX IF NOT EXISTS idx_contents_template
    ON contents(template_id);
