-- Menús de navegación personalizados jerárquicos (estilo Liferay Navigation Menus).
-- Pueden contener enlaces a páginas del sitio (pageSlug), URLs internas/externas y submenús anidados.

CREATE TABLE IF NOT EXISTS cms_navigation_menus (
    id          UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID         NOT NULL REFERENCES instances(id) ON DELETE CASCADE,
    site_id     UUID         REFERENCES sites(id) ON DELETE CASCADE,
    code        VARCHAR(100) NOT NULL,
    name        VARCHAR(255) NOT NULL,
    description TEXT,
    items_json  TEXT         NOT NULL DEFAULT '[]',
    is_active   BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    created_by  UUID,
    updated_by  UUID,
    version     BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_cms_nav_menus_instance_code UNIQUE (instance_id, code)
);

CREATE INDEX IF NOT EXISTS idx_cms_nav_menus_instance_site
    ON cms_navigation_menus(instance_id, site_id);

COMMENT ON TABLE cms_navigation_menus IS 'Menús de navegación personalizados con estructura jerárquica JSON.';
