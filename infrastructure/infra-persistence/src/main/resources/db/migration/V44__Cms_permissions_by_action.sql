-- Flyway Migration: V44__Cms_permissions_by_action.sql
-- ADR-0057, fase 4: las pantallas del CMS pasan de hasAnyRole('ADMIN','SUPER_ADMIN','EDITOR','VIEWER') a permisos
-- por acción. Para que EDITOR y VIEWER no pierdan nada de lo que hoy abren por su rol, reciben el permiso
-- equivalente. ADMIN y SUPER_ADMIN no lo necesitan (AccessService les da todo).
--
-- Los permisos se crean aquí si faltan (instalación nueva: el registro los crea después, al arrancar, y entonces
-- solo actualiza etiquetas). Las etiquetas definitivas las pone PermissionRegistry desde CmsPermissions.

CREATE TEMPORARY TABLE tmp_cms_perm (name VARCHAR(200), scopes VARCHAR(50), label VARCHAR(200), grp VARCHAR(100))
    ON COMMIT DROP;
INSERT INTO tmp_cms_perm (name, scopes, label, grp) VALUES
    ('cms:sites:read',        'INSTANCE',      'Ver la lista de sitios',                 'Sitios: diseño y navegación'),
    ('cms:menus:manage',      'INSTANCE,SITE', 'Editar menús',                           'Sitios: diseño y navegación'),
    ('cms:media:manage',      'INSTANCE,SITE', 'Subir y editar documentos y multimedia', 'Sitios: páginas y contenido'),
    ('cms:structures:read',   'INSTANCE',      'Ver estructuras',                        'Sitios: modelos y plantillas'),
    ('cms:structures:write',  'INSTANCE',      'Crear y editar estructuras',             'Sitios: modelos y plantillas'),
    ('cms:templates:read',    'INSTANCE',      'Ver plantillas',                         'Sitios: modelos y plantillas'),
    ('cms:templates:write',   'INSTANCE',      'Crear y editar plantillas de contenido y de visualización', 'Sitios: modelos y plantillas'),
    ('cms:components:read',   'INSTANCE',      'Ver componentes',                        'Sitios: modelos y plantillas'),
    ('cms:components:write',  'INSTANCE',      'Crear y editar componentes',             'Sitios: modelos y plantillas');

INSERT INTO permissions (name, resource, action, description, module, label, group_name, scopes, origin)
SELECT t.name, split_part(t.name, ':', 2), split_part(t.name, ':', 3), NULL, 'cms', t.label, t.grp, t.scopes, 'declared'
FROM tmp_cms_perm t
WHERE NOT EXISTS (SELECT 1 FROM permissions p WHERE p.name = t.name AND p.instance_id IS NULL);

-- Lo que cada rol del sistema abría por rol antes de esta fase.
CREATE TEMPORARY TABLE tmp_cms_grant (role_name VARCHAR(100), perm VARCHAR(200)) ON COMMIT DROP;
INSERT INTO tmp_cms_grant (role_name, perm) VALUES
    ('EDITOR', 'cms:sites:read'),
    ('EDITOR', 'cms:menus:manage'),
    ('EDITOR', 'cms:media:manage'),
    ('EDITOR', 'cms:structures:read'),
    ('EDITOR', 'cms:structures:write'),
    ('EDITOR', 'cms:templates:read'),
    ('EDITOR', 'cms:templates:write'),
    ('EDITOR', 'cms:components:read'),
    ('EDITOR', 'cms:components:write'),
    ('VIEWER', 'cms:sites:read'),
    ('VIEWER', 'cms:components:read');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM tmp_cms_grant g
JOIN roles r       ON r.name = g.role_name AND r.instance_id IS NULL
JOIN permissions p ON p.name = g.perm AND p.instance_id IS NULL
ON CONFLICT DO NOTHING;
