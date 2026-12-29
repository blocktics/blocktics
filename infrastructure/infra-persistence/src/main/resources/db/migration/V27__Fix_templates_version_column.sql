-- V27__Fix_templates_version_column.sql
-- Alinear templates.version con BaseEntity @Version (BIGINT) y permitir
-- code único por instancia incluso cuando site_id es NULL (plantillas globales de instancia).

ALTER TABLE templates
    ALTER COLUMN version TYPE BIGINT;

CREATE UNIQUE INDEX IF NOT EXISTS idx_templates_instance_code_global
    ON templates(instance_id, code)
    WHERE site_id IS NULL;
