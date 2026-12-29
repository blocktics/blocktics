-- V19: Esquema centralizado para la app Forms con aislamiento tenant
CREATE TABLE IF NOT EXISTS forms_forms (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID NOT NULL REFERENCES instances(id) ON DELETE CASCADE,
    title VARCHAR(500) NOT NULL,
    slug VARCHAR(500),
    description TEXT,
    fields_json TEXT,
    status VARCHAR(50) NOT NULL DEFAULT 'DRAFT',
    created_by UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_forms_instance ON forms_forms(instance_id);
CREATE UNIQUE INDEX IF NOT EXISTS idx_forms_slug ON forms_forms(instance_id, slug) WHERE slug IS NOT NULL;

CREATE TABLE IF NOT EXISTS forms_submissions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID NOT NULL REFERENCES instances(id) ON DELETE CASCADE,
    form_id UUID NOT NULL REFERENCES forms_forms(id) ON DELETE CASCADE,
    data_json TEXT NOT NULL,
    submitted_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    submitter_ip VARCHAR(50),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_submissions_form ON forms_submissions(form_id);
CREATE INDEX IF NOT EXISTS idx_submissions_instance ON forms_submissions(instance_id);
