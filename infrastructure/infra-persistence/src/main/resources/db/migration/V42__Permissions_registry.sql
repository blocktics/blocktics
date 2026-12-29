-- Flyway Migration: V42__Permissions_registry.sql
-- ADR-0057, fase 1: los módulos declaran sus permisos y un registro los sincroniza al arrancar.
--
--   module      primer segmento del nombre (cms, workflows, objects…)
--   label       nombre legible de la acción, para el gestor de roles
--   group_name  grupo legible donde se muestra en el gestor
--   scopes      INSTANCE o INSTANCE,SITE (SITE = se puede dar desde un rol de sitio)
--   origin      declared (lo declara un módulo), dynamic (lo genera un recurso), legacy (sembrado por SQL)
--   deprecated  ya no se ofrece en el gestor; los roles que lo tienen lo conservan
--   instance_id permisos dinámicos de una instancia (objetos, flujos, tableros); NULL = de plataforma

ALTER TABLE permissions ADD COLUMN IF NOT EXISTS module      VARCHAR(100);
ALTER TABLE permissions ADD COLUMN IF NOT EXISTS label       VARCHAR(200);
ALTER TABLE permissions ADD COLUMN IF NOT EXISTS group_name  VARCHAR(100);
ALTER TABLE permissions ADD COLUMN IF NOT EXISTS scopes      VARCHAR(50)  NOT NULL DEFAULT 'INSTANCE';
ALTER TABLE permissions ADD COLUMN IF NOT EXISTS origin      VARCHAR(20)  NOT NULL DEFAULT 'legacy';
ALTER TABLE permissions ADD COLUMN IF NOT EXISTS deprecated  BOOLEAN      NOT NULL DEFAULT FALSE;
ALTER TABLE permissions ADD COLUMN IF NOT EXISTS instance_id UUID REFERENCES instances(id) ON DELETE CASCADE;

-- El nombre deja de ser único global: un permiso dinámico se repite en cada instancia.
ALTER TABLE permissions DROP CONSTRAINT IF EXISTS permissions_name_key;
CREATE UNIQUE INDEX IF NOT EXISTS ux_permissions_global_name
    ON permissions (name) WHERE instance_id IS NULL;
CREATE UNIQUE INDEX IF NOT EXISTS ux_permissions_instance_name
    ON permissions (instance_id, name) WHERE instance_id IS NOT NULL;

UPDATE permissions SET module = split_part(name, ':', 1) WHERE module IS NULL;

-- Permisos sin módulo (ADR-0057 §2): cada rol que los tenga recibe su equivalente cms:*.
CREATE TEMPORARY TABLE tmp_legacy_permission_map (legacy VARCHAR(200), replacement VARCHAR(200)) ON COMMIT DROP;
INSERT INTO tmp_legacy_permission_map (legacy, replacement) VALUES
    ('content:create',   'cms:content:write'),
    ('content:update',   'cms:content:write'),
    ('content:delete',   'cms:content:write'),
    ('content:write',    'cms:content:write'),
    ('content:read',     'cms:content:read'),
    ('content:publish',  'cms:content:publish'),
    ('pages:read',       'cms:pages:read'),
    ('pages:write',      'cms:pages:write'),
    ('components:read',  'cms:components:read'),
    ('components:write', 'cms:components:write'),
    ('sites:manage',     'cms:sites:manage');

INSERT INTO role_permissions (role_id, permission_id)
SELECT DISTINCT rp.role_id, np.id
FROM role_permissions rp
JOIN permissions op               ON op.id = rp.permission_id
JOIN tmp_legacy_permission_map m  ON m.legacy = op.name
JOIN permissions np               ON np.name = m.replacement AND np.instance_id IS NULL
ON CONFLICT DO NOTHING;

UPDATE permissions p
SET deprecated = TRUE, origin = 'legacy'
FROM tmp_legacy_permission_map m
WHERE p.name = m.legacy AND p.instance_id IS NULL;
