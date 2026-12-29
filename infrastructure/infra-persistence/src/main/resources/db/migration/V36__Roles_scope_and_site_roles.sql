-- Flyway Migration: V36__Roles_scope_and_site_roles.sql
-- Agrega soporte para Roles Globales (scope='GLOBAL') vs Roles de Sitio (scope='SITE', estilo Liferay)
-- y la tabla de asignación user_site_roles (usuario + sitio + rol de sitio).

ALTER TABLE roles
    ADD COLUMN IF NOT EXISTS scope VARCHAR(20) NOT NULL DEFAULT 'GLOBAL';

CREATE INDEX IF NOT EXISTS ix_roles_scope ON roles (scope);

-- Sembrar 3 roles de sitio predefinidos del sistema (idempotente)
INSERT INTO roles (id, name, instance_id, description, level, scope)
SELECT gen_random_uuid(), 'SITE_ADMIN', NULL, 'Administrador de Sitio', 70, 'SITE'
WHERE NOT EXISTS (SELECT 1 FROM roles WHERE name = 'SITE_ADMIN' AND instance_id IS NULL);

INSERT INTO roles (id, name, instance_id, description, level, scope)
SELECT gen_random_uuid(), 'SITE_EDITOR', NULL, 'Editor de Sitio', 40, 'SITE'
WHERE NOT EXISTS (SELECT 1 FROM roles WHERE name = 'SITE_EDITOR' AND instance_id IS NULL);

INSERT INTO roles (id, name, instance_id, description, level, scope)
SELECT gen_random_uuid(), 'SITE_MEMBER', NULL, 'Miembro de Sitio', 20, 'SITE'
WHERE NOT EXISTS (SELECT 1 FROM roles WHERE name = 'SITE_MEMBER' AND instance_id IS NULL);

-- Tabla de asignación de roles de sitio a usuarios (desacoplada de app-cms mediante site_id UUID)
CREATE TABLE IF NOT EXISTS user_site_roles (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID NOT NULL REFERENCES instances(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    site_id UUID NOT NULL,
    role_id UUID NOT NULL REFERENCES roles(id) ON DELETE CASCADE,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_user_site_role UNIQUE (user_id, site_id, role_id)
);

CREATE INDEX IF NOT EXISTS ix_user_site_roles_user ON user_site_roles (user_id);
CREATE INDEX IF NOT EXISTS ix_user_site_roles_site ON user_site_roles (site_id);
CREATE INDEX IF NOT EXISTS ix_user_site_roles_instance ON user_site_roles (instance_id);
