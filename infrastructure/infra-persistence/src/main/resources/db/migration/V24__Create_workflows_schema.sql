-- V24: Esquema centralizado para el motor de Workflows (reemplaza forms aislados)
CREATE TABLE IF NOT EXISTS wf_definitions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID NOT NULL REFERENCES instances(id) ON DELETE CASCADE,
    site_id UUID REFERENCES sites(id) ON DELETE SET NULL,
    name VARCHAR(255) NOT NULL,
    slug VARCHAR(255) NOT NULL,
    code VARCHAR(100),
    description TEXT,
    category VARCHAR(100) DEFAULT 'STANDARD',
    status VARCHAR(50) NOT NULL DEFAULT 'DRAFT',
    definition_version INT NOT NULL DEFAULT 1,
    settings_json TEXT DEFAULT '{}',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_wf_def_instance ON wf_definitions(instance_id);
CREATE INDEX IF NOT EXISTS idx_wf_def_site ON wf_definitions(site_id);
CREATE UNIQUE INDEX IF NOT EXISTS idx_wf_def_instance_slug ON wf_definitions(instance_id, slug);

CREATE TABLE IF NOT EXISTS wf_steps (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    workflow_id UUID NOT NULL REFERENCES wf_definitions(id) ON DELETE CASCADE,
    step_key VARCHAR(100) NOT NULL,
    title VARCHAR(255) NOT NULL,
    step_type VARCHAR(50) NOT NULL DEFAULT 'SCREEN_FORM',
    order_index INT NOT NULL DEFAULT 0,
    schema_data TEXT DEFAULT '{}',
    transitions_json TEXT DEFAULT '{}',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_wf_steps_workflow ON wf_steps(workflow_id);
CREATE UNIQUE INDEX IF NOT EXISTS idx_wf_steps_wf_key ON wf_steps(workflow_id, step_key);

CREATE TABLE IF NOT EXISTS wf_instances (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID NOT NULL REFERENCES instances(id) ON DELETE CASCADE,
    workflow_id UUID NOT NULL REFERENCES wf_definitions(id) ON DELETE CASCADE,
    user_id UUID,
    session_id VARCHAR(100),
    current_step_key VARCHAR(100) NOT NULL,
    status VARCHAR(50) NOT NULL DEFAULT 'IN_PROGRESS',
    context_data TEXT NOT NULL DEFAULT '{}',
    submitter_ip VARCHAR(50),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_wf_inst_workflow ON wf_instances(workflow_id);
CREATE INDEX IF NOT EXISTS idx_wf_inst_instance ON wf_instances(instance_id);
CREATE INDEX IF NOT EXISTS idx_wf_inst_user ON wf_instances(instance_id, user_id);
CREATE INDEX IF NOT EXISTS idx_wf_inst_status ON wf_instances(workflow_id, status);

CREATE TABLE IF NOT EXISTS wf_step_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID NOT NULL REFERENCES instances(id) ON DELETE CASCADE,
    workflow_instance_id UUID NOT NULL REFERENCES wf_instances(id) ON DELETE CASCADE,
    step_key VARCHAR(100) NOT NULL,
    step_data TEXT NOT NULL DEFAULT '{}',
    result_transition VARCHAR(100),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_wf_logs_instance ON wf_step_logs(workflow_instance_id);

