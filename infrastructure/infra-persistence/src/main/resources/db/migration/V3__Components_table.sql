-- Flyway Migration: V3__Components_table.sql
-- Tabla de componentes (Core Básico, Core Opcional, Módulos)

CREATE TABLE components (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE,
    organization_id UUID REFERENCES organizations(id) ON DELETE SET NULL,
    site_id UUID REFERENCES sites(id) ON DELETE SET NULL,
    code VARCHAR(100) NOT NULL, -- Código único del componente
    name VARCHAR(255) NOT NULL,
    description TEXT,
    type VARCHAR(50) NOT NULL, -- CORE_BASIC, CORE_OPTIONAL, MODULE
    category VARCHAR(100), -- CONTENT, USER, SEARCH, WORKFLOW, etc.
    version VARCHAR(50) NOT NULL, -- Versión del componente
    is_enabled BOOLEAN NOT NULL DEFAULT true, -- Habilitado/Deshabilitado
    is_required BOOLEAN NOT NULL DEFAULT false, -- Requerido (solo para CORE_BASIC)
    config JSONB, -- Configuración específica del componente
    dependencies JSONB, -- Componentes de los que depende
    metadata JSONB, -- Metadata adicional
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version_number INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT components_code_unique UNIQUE (instance_id, organization_id, site_id, code),
    CONSTRAINT components_type_check CHECK (type IN ('CORE_BASIC', 'CORE_OPTIONAL', 'MODULE')),
    CONSTRAINT components_required_check CHECK (
        is_required = false OR type = 'CORE_BASIC'
    )
);

CREATE INDEX idx_components_instance ON components(instance_id);
CREATE INDEX idx_components_organization ON components(organization_id);
CREATE INDEX idx_components_site ON components(site_id);
CREATE INDEX idx_components_type ON components(type);
CREATE INDEX idx_components_enabled ON components(is_enabled);
CREATE INDEX idx_components_code ON components(code);
CREATE INDEX idx_components_category ON components(category);
CREATE INDEX idx_components_config_gin ON components USING GIN (config);
CREATE INDEX idx_components_dependencies_gin ON components USING GIN (dependencies);

-- Insertar componentes core básicos
INSERT INTO components (id, instance_id, code, name, description, type, category, version, is_enabled, is_required, config) VALUES
    (gen_random_uuid(), NULL, 'content-management', 'Content Management', 'Gestión de contenidos básica', 'CORE_BASIC', 'CONTENT', '1.0.0', true, true, '{}'),
    (gen_random_uuid(), NULL, 'user-management', 'User Management', 'Gestión de usuarios', 'CORE_BASIC', 'USER', '1.0.0', true, true, '{}'),
    (gen_random_uuid(), NULL, 'page-management', 'Page Management', 'Gestión de páginas', 'CORE_BASIC', 'CONTENT', '1.0.0', true, true, '{}'),
    (gen_random_uuid(), NULL, 'site-management', 'Site Management', 'Gestión de sitios', 'CORE_BASIC', 'CONTENT', '1.0.0', true, true, '{}');

