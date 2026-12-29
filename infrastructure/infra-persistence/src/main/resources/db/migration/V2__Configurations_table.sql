-- Flyway Migration: V2__Configurations_table.sql
-- Tabla de configuraciones multi-nivel

CREATE TABLE configurations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE,
    organization_id UUID REFERENCES organizations(id) ON DELETE CASCADE,
    site_id UUID REFERENCES sites(id) ON DELETE CASCADE,
    page_id UUID REFERENCES pages(id) ON DELETE CASCADE,
    category VARCHAR(100) NOT NULL, -- UI, BEHAVIOR, INTEGRATION, etc.
    key VARCHAR(255) NOT NULL,
    value JSONB NOT NULL, -- Valor flexible
    type VARCHAR(50) NOT NULL, -- STRING, NUMBER, BOOLEAN, JSON, ARRAY, etc.
    description TEXT,
    is_active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT configurations_level_check CHECK (
        (instance_id IS NOT NULL AND organization_id IS NULL AND site_id IS NULL AND page_id IS NULL) OR
        (organization_id IS NOT NULL AND site_id IS NULL AND page_id IS NULL) OR
        (site_id IS NOT NULL AND page_id IS NULL) OR
        (page_id IS NOT NULL)
    ),
    CONSTRAINT configurations_unique_key UNIQUE (instance_id, organization_id, site_id, page_id, category, key)
);

CREATE INDEX idx_configurations_instance ON configurations(instance_id);
CREATE INDEX idx_configurations_organization ON configurations(organization_id);
CREATE INDEX idx_configurations_site ON configurations(site_id);
CREATE INDEX idx_configurations_page ON configurations(page_id);
CREATE INDEX idx_configurations_category ON configurations(category);
CREATE INDEX idx_configurations_key ON configurations(key);
CREATE INDEX idx_configurations_active ON configurations(is_active);
CREATE INDEX idx_configurations_value_gin ON configurations USING GIN (value);

