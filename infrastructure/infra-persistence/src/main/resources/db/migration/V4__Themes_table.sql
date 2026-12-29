-- Flyway Migration: V4__Themes_table.sql
-- Tabla de temas configurables

CREATE TABLE themes (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE,
    organization_id UUID REFERENCES organizations(id) ON DELETE SET NULL,
    site_id UUID REFERENCES sites(id) ON DELETE SET NULL,
    name VARCHAR(255) NOT NULL,
    code VARCHAR(100) NOT NULL,
    description TEXT,
    is_default BOOLEAN NOT NULL DEFAULT false,
    css_variables JSONB NOT NULL, -- Variables CSS personalizables
    custom_css TEXT, -- CSS personalizado adicional
    config JSONB, -- Configuración del tema
    is_active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT themes_code_unique UNIQUE (instance_id, organization_id, site_id, code)
);

CREATE INDEX idx_themes_instance ON themes(instance_id);
CREATE INDEX idx_themes_organization ON themes(organization_id);
CREATE INDEX idx_themes_site ON themes(site_id);
CREATE INDEX idx_themes_default ON themes(is_default);
CREATE INDEX idx_themes_active ON themes(is_active);
CREATE INDEX idx_themes_css_variables_gin ON themes USING GIN (css_variables);

-- Agregar foreign key a sites.theme_id
ALTER TABLE sites ADD CONSTRAINT sites_theme_fk 
    FOREIGN KEY (theme_id) REFERENCES themes(id) ON DELETE SET NULL;

