-- Flyway Migration: V1__Initial_schema.sql
-- Esquema inicial de base de datos para BlockTics
-- Este archivo contiene solo las tablas core multi-tenant básicas

-- Extensiones necesarias
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";
CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- 1. Instancias (instances)
CREATE TABLE instances (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(255) NOT NULL,
    domain VARCHAR(255) UNIQUE NOT NULL,
    status VARCHAR(50) NOT NULL DEFAULT 'ACTIVE', -- ACTIVE, INACTIVE, SUSPENDED
    config JSONB, -- Configuración específica de la instancia
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT instances_domain_unique UNIQUE (domain)
);

CREATE INDEX idx_instances_status ON instances(status);
CREATE INDEX idx_instances_domain ON instances(domain);
CREATE INDEX idx_instances_config_gin ON instances USING GIN (config);

-- 2. Organizaciones (organizations)
CREATE TABLE organizations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID NOT NULL REFERENCES instances(id) ON DELETE CASCADE,
    parent_organization_id UUID REFERENCES organizations(id) ON DELETE SET NULL,
    name VARCHAR(255) NOT NULL,
    code VARCHAR(100) NOT NULL,
    description TEXT,
    type VARCHAR(50) NOT NULL DEFAULT 'STANDARD', -- STANDARD, DEPARTMENT, TEAM, etc.
    status VARCHAR(50) NOT NULL DEFAULT 'ACTIVE', -- ACTIVE, INACTIVE
    config JSONB, -- Configuración específica de la organización
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT organizations_instance_code_unique UNIQUE (instance_id, code)
);

CREATE INDEX idx_organizations_instance ON organizations(instance_id);
CREATE INDEX idx_organizations_parent ON organizations(parent_organization_id);
CREATE INDEX idx_organizations_status ON organizations(status);
CREATE INDEX idx_organizations_instance_code ON organizations(instance_id, code);
CREATE INDEX idx_organizations_config_gin ON organizations USING GIN (config);

-- 3. Sitios (sites)
CREATE TABLE sites (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id UUID NOT NULL REFERENCES organizations(id) ON DELETE CASCADE,
    name VARCHAR(255) NOT NULL,
    code VARCHAR(100) NOT NULL,
    domain VARCHAR(255), -- Dominio del sitio (opcional)
    description TEXT,
    theme_id UUID, -- Referencia a themes (se creará después)
    locale VARCHAR(10) NOT NULL DEFAULT 'es', -- Idioma principal
    status VARCHAR(50) NOT NULL DEFAULT 'ACTIVE',
    config JSONB, -- Configuración específica del sitio
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT sites_organization_code_unique UNIQUE (organization_id, code)
);

CREATE UNIQUE INDEX idx_sites_domain_unique ON sites(domain) WHERE domain IS NOT NULL;

CREATE INDEX idx_sites_organization ON sites(organization_id);
CREATE INDEX idx_sites_status ON sites(status);
-- idx_sites_domain_unique ya creado como partial unique index tras CREATE TABLE sites
CREATE INDEX idx_sites_organization_code ON sites(organization_id, code);
CREATE INDEX idx_sites_config_gin ON sites USING GIN (config);

-- 4. Tipos de Página (page_types)
CREATE TABLE page_types (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE, -- NULL = global
    code VARCHAR(100) NOT NULL,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    icon VARCHAR(100),
    default_structure_id UUID, -- Referencia a content_structures (se creará después)
    default_template_id UUID, -- Referencia a templates (se creará después)
    config JSONB, -- Configuración específica del tipo
    is_active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT page_types_code_unique UNIQUE (instance_id, code)
);

CREATE INDEX idx_page_types_instance ON page_types(instance_id);
CREATE INDEX idx_page_types_code ON page_types(code);
CREATE INDEX idx_page_types_active ON page_types(is_active);
CREATE INDEX idx_page_types_config_gin ON page_types USING GIN (config);

-- 5. Páginas (pages)
CREATE TABLE pages (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    site_id UUID NOT NULL REFERENCES sites(id) ON DELETE CASCADE,
    parent_page_id UUID REFERENCES pages(id) ON DELETE SET NULL,
    page_type_id UUID NOT NULL REFERENCES page_types(id),
    title VARCHAR(255) NOT NULL,
    slug VARCHAR(255) NOT NULL,
    description TEXT,
    is_public BOOLEAN NOT NULL DEFAULT false,
    is_published BOOLEAN NOT NULL DEFAULT false,
    published_at TIMESTAMP,
    template_id UUID, -- Referencia a templates (se creará después)
    structure_id UUID, -- Referencia a content_structures (se creará después)
    order_index INTEGER NOT NULL DEFAULT 0,
    metadata JSONB,
    config JSONB,
    status VARCHAR(50) NOT NULL DEFAULT 'DRAFT', -- DRAFT, PUBLISHED, ARCHIVED
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT pages_site_slug_unique UNIQUE (site_id, slug)
);

CREATE INDEX idx_pages_site ON pages(site_id);
CREATE INDEX idx_pages_parent ON pages(parent_page_id);
CREATE INDEX idx_pages_type ON pages(page_type_id);
CREATE INDEX idx_pages_status ON pages(status);
CREATE INDEX idx_pages_public ON pages(is_public);
CREATE INDEX idx_pages_published ON pages(is_published);
CREATE INDEX idx_pages_site_slug ON pages(site_id, slug);
CREATE INDEX idx_pages_site_status ON pages(site_id, status);
CREATE INDEX idx_pages_metadata_gin ON pages USING GIN (metadata);
CREATE INDEX idx_pages_config_gin ON pages USING GIN (config);

-- 6. Estructuras de Contenido (content_structures)
CREATE TABLE content_structures (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE, -- NULL = global
    site_id UUID REFERENCES sites(id) ON DELETE CASCADE, -- NULL = compartida
    name VARCHAR(255) NOT NULL,
    code VARCHAR(100) NOT NULL,
    description TEXT,
    fields JSONB NOT NULL, -- Array de definiciones de campos
    is_active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT content_structures_code_unique UNIQUE (instance_id, site_id, code)
);

CREATE INDEX idx_content_structures_instance ON content_structures(instance_id);
CREATE INDEX idx_content_structures_site ON content_structures(site_id);
CREATE INDEX idx_content_structures_code ON content_structures(code);
CREATE INDEX idx_content_structures_active ON content_structures(is_active);
CREATE INDEX idx_content_structures_fields_gin ON content_structures USING GIN (fields);

-- 7. Plantillas (templates)
CREATE TABLE templates (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE,
    site_id UUID REFERENCES sites(id) ON DELETE CASCADE,
    name VARCHAR(255) NOT NULL,
    code VARCHAR(100) NOT NULL,
    description TEXT,
    type VARCHAR(50) NOT NULL, -- PAGE, CONTENT, COMPONENT
    content TEXT NOT NULL,
    css TEXT,
    js TEXT,
    variables JSONB,
    is_active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT templates_code_unique UNIQUE (instance_id, site_id, code)
);

CREATE INDEX idx_sites_theme ON sites(theme_id);

CREATE INDEX idx_templates_instance ON templates(instance_id);
CREATE INDEX idx_templates_site ON templates(site_id);
CREATE INDEX idx_templates_type ON templates(type);
CREATE INDEX idx_templates_active ON templates(is_active);
CREATE INDEX idx_templates_variables_gin ON templates USING GIN (variables);

-- 8. Contenidos (contents)
CREATE TABLE contents (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    page_id UUID NOT NULL REFERENCES pages(id) ON DELETE CASCADE,
    structure_id UUID REFERENCES content_structures(id),
    title VARCHAR(255) NOT NULL,
    content TEXT NOT NULL,
    data JSONB, -- Datos estructurados según content_structure
    order_index INTEGER NOT NULL DEFAULT 0,
    metadata JSONB,
    status VARCHAR(50) NOT NULL DEFAULT 'DRAFT', -- DRAFT, PUBLISHED, ARCHIVED
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1
);

CREATE INDEX idx_contents_page ON contents(page_id);
CREATE INDEX idx_contents_structure ON contents(structure_id);
CREATE INDEX idx_contents_status ON contents(status);
CREATE INDEX idx_contents_data_gin ON contents USING GIN (data);
CREATE INDEX idx_contents_metadata_gin ON contents USING GIN (metadata);

-- Insertar tipos de página predefinidos
INSERT INTO page_types (id, instance_id, code, name, description, config) VALUES
    (gen_random_uuid(), NULL, 'BLOG', 'Blog', 'Página tipo blog con posts y categorías', '{"hasCategories": true, "hasTags": true}'),
    (gen_random_uuid(), NULL, 'CONTENT', 'Contenido', 'Página de contenido estático', '{"hasCategories": false, "hasTags": false}'),
    (gen_random_uuid(), NULL, 'WIKI', 'Wiki', 'Página tipo wiki con categorías y enlaces internos', '{"hasCategories": true, "hasTags": true, "hasInternalLinks": true}'),
    (gen_random_uuid(), NULL, 'PERSONAL', 'Personal', 'Página personal tipo hoja de vida', '{"hasCategories": false, "hasTags": false, "hasTimeline": true}');

