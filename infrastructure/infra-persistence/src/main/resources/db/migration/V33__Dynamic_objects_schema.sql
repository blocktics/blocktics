-- V33__Dynamic_objects_schema.sql
-- Metadatos de Objetos Dinámicos (estilo Liferay Objects) que generan tablas físicas obj_* en PostgreSQL.

CREATE TABLE IF NOT EXISTS object_definitions (
    id          UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID         NOT NULL REFERENCES instances(id) ON DELETE CASCADE,
    site_id     UUID         REFERENCES sites(id) ON DELETE CASCADE,
    name        VARCHAR(255) NOT NULL,
    plural_name VARCHAR(255) NOT NULL,
    code        VARCHAR(64)  NOT NULL,
    table_name  VARCHAR(100) NOT NULL,
    description TEXT,
    status      VARCHAR(30)  NOT NULL DEFAULT 'DRAFT', -- DRAFT | PUBLISHED | ARCHIVED
    fields      JSONB        NOT NULL DEFAULT '[]'::jsonb,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    created_by  UUID,
    updated_by  UUID,
    version     BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_object_definitions_instance_code UNIQUE (instance_id, code),
    CONSTRAINT uq_object_definitions_table_name UNIQUE (table_name)
);

CREATE INDEX IF NOT EXISTS idx_object_definitions_instance ON object_definitions(instance_id);
CREATE INDEX IF NOT EXISTS idx_object_definitions_status   ON object_definitions(instance_id, status);

CREATE TABLE IF NOT EXISTS object_relationships (
    id                UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id       UUID         NOT NULL REFERENCES instances(id) ON DELETE CASCADE,
    source_object_id  UUID         NOT NULL REFERENCES object_definitions(id) ON DELETE CASCADE,
    target_object_id  UUID         NOT NULL REFERENCES object_definitions(id) ON DELETE RESTRICT,
    name              VARCHAR(64)  NOT NULL,
    label             VARCHAR(255) NOT NULL,
    relationship_type VARCHAR(20)  NOT NULL, -- ONE_TO_MANY | MANY_TO_MANY
    fk_column_name    VARCHAR(100),
    join_table_name   VARCHAR(100),
    applied_to_db     BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    created_by        UUID,
    updated_by        UUID,
    version           BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_object_relationships_source_name UNIQUE (source_object_id, name)
);

CREATE INDEX IF NOT EXISTS idx_object_relationships_source ON object_relationships(source_object_id);
CREATE INDEX IF NOT EXISTS idx_object_relationships_target ON object_relationships(target_object_id);

COMMENT ON TABLE object_definitions   IS 'Definiciones de objetos dinámicos que generan tablas físicas obj_* al publicarse.';
COMMENT ON TABLE object_relationships IS 'Relaciones 1:N (FK) y N:M (tabla puente) entre objetos dinámicos.';
