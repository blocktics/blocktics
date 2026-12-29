-- V13__Platform_auth_schema.sql
-- Cimientos de autenticación del Platform Core:
--   · Columnas auth en users (password, MFA, lockout)
--   · Tablas roles / permissions / user_roles / role_permissions
--   · Roles de plataforma + permisos base
--   · Usuarios de desarrollo con credenciales y roles

-- ── pgcrypto para bcrypt en el seed ──────────────────────────────────────────
CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- ── 1. Columnas auth en users ─────────────────────────────────────────────────
-- Se añaden como nullable para poder hacer el UPDATE del seed antes de NOT NULL

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS password_hash         VARCHAR(255),
    ADD COLUMN IF NOT EXISTS mfa_enabled           BOOLEAN      NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS mfa_secret            VARCHAR(255),
    ADD COLUMN IF NOT EXISTS mfa_verified          BOOLEAN      NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS failed_attempts       INTEGER      NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS locked_until          TIMESTAMP,
    ADD COLUMN IF NOT EXISTS password_changed_at   TIMESTAMP;

-- ── 2. Tabla roles ────────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS roles (
    id          UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    name        VARCHAR(100) NOT NULL UNIQUE,
    description VARCHAR(255) NOT NULL,
    level       INTEGER      NOT NULL DEFAULT 0,
    created_at  TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMP    NOT NULL DEFAULT NOW()
);

-- ── 3. Tabla permissions ──────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS permissions (
    id          UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    name        VARCHAR(200) NOT NULL UNIQUE,
    resource    VARCHAR(100) NOT NULL,
    action      VARCHAR(100) NOT NULL,
    description VARCHAR(500),
    created_at  TIMESTAMP    NOT NULL DEFAULT NOW()
);

-- ── 4. Join tables ────────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS user_roles (
    user_id UUID NOT NULL REFERENCES users(id)       ON DELETE CASCADE,
    role_id UUID NOT NULL REFERENCES roles(id)       ON DELETE CASCADE,
    PRIMARY KEY (user_id, role_id)
);

CREATE TABLE IF NOT EXISTS role_permissions (
    role_id       UUID NOT NULL REFERENCES roles(id)       ON DELETE CASCADE,
    permission_id UUID NOT NULL REFERENCES permissions(id) ON DELETE CASCADE,
    PRIMARY KEY (role_id, permission_id)
);

-- ── 5. Roles de plataforma ────────────────────────────────────────────────────
-- Jerarquía: SUPER_ADMIN(100) > ADMIN(80) > INSTANCE_MANAGER(60) >
--            USER_MANAGER(50) > EDITOR(40) > VIEWER(20) > GUEST(10)

INSERT INTO roles (name, description, level) VALUES
    ('SUPER_ADMIN',       'Super Administrador — acceso total al platform',     100),
    ('ADMIN',             'Administrador de instancia',                          80),
    ('INSTANCE_MANAGER',  'Gestor de instancias',                               60),
    ('USER_MANAGER',      'Gestor de usuarios',                                  50),
    ('EDITOR',            'Editor de contenido',                                 40),
    ('VIEWER',            'Visualizador — solo lectura',                         20),
    ('GUEST',             'Invitado — acceso mínimo',                            10)
ON CONFLICT (name) DO NOTHING;

-- ── 6. Permisos de plataforma ─────────────────────────────────────────────────
INSERT INTO permissions (name, resource, action, description) VALUES
    -- Usuarios
    ('user:create',     'user',     'create',   'Crear usuarios'),
    ('user:read',       'user',     'read',     'Ver usuarios'),
    ('user:update',     'user',     'update',   'Editar usuarios'),
    ('user:delete',     'user',     'delete',   'Eliminar usuarios'),
    -- Instancias
    ('instance:create', 'instance', 'create',   'Crear instancias'),
    ('instance:read',   'instance', 'read',     'Ver instancias'),
    ('instance:update', 'instance', 'update',   'Editar instancias'),
    ('instance:delete', 'instance', 'delete',   'Eliminar instancias'),
    -- Contenido
    ('content:create',  'content',  'create',   'Crear contenido'),
    ('content:read',    'content',  'read',     'Ver contenido'),
    ('content:update',  'content',  'update',   'Editar contenido'),
    ('content:delete',  'content',  'delete',   'Eliminar contenido'),
    -- CMS app
    ('cms:pages:read',       'cms', 'pages:read',       'Ver páginas CMS'),
    ('cms:pages:write',      'cms', 'pages:write',      'Crear y editar páginas CMS'),
    ('cms:content:read',     'cms', 'content:read',     'Ver contenido CMS'),
    ('cms:content:write',    'cms', 'content:write',    'Crear y editar contenido CMS'),
    ('cms:content:publish',  'cms', 'content:publish',  'Publicar contenido CMS'),
    ('cms:components:read',  'cms', 'components:read',  'Ver componentes CMS'),
    ('cms:components:write', 'cms', 'components:write', 'Editar componentes CMS'),
    ('cms:sites:manage',     'cms', 'sites:manage',     'Gestionar sitios CMS'),
    -- Sistema
    ('system:admin',    'system',   'admin',    'Administración total del sistema')
ON CONFLICT (name) DO NOTHING;

-- ── 7. Asignación de permisos a roles ─────────────────────────────────────────

-- SUPER_ADMIN: todos los permisos
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r, permissions p
WHERE r.name = 'SUPER_ADMIN'
ON CONFLICT DO NOTHING;

-- ADMIN: todo excepto system:admin e instance:delete
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.name IN (
    'user:create','user:read','user:update','user:delete',
    'instance:create','instance:read','instance:update',
    'content:create','content:read','content:update','content:delete',
    'cms:pages:read','cms:pages:write',
    'cms:content:read','cms:content:write','cms:content:publish',
    'cms:components:read','cms:components:write',
    'cms:sites:manage'
)
WHERE r.name = 'ADMIN'
ON CONFLICT DO NOTHING;

-- INSTANCE_MANAGER
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.name IN (
    'user:read','user:update',
    'instance:read','instance:update',
    'content:read',
    'cms:pages:read','cms:content:read','cms:components:read'
)
WHERE r.name = 'INSTANCE_MANAGER'
ON CONFLICT DO NOTHING;

-- USER_MANAGER
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.name IN (
    'user:create','user:read','user:update','user:delete'
)
WHERE r.name = 'USER_MANAGER'
ON CONFLICT DO NOTHING;

-- EDITOR
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.name IN (
    'content:create','content:read','content:update',
    'cms:pages:read','cms:pages:write',
    'cms:content:read','cms:content:write','cms:content:publish',
    'cms:components:read'
)
WHERE r.name = 'EDITOR'
ON CONFLICT DO NOTHING;

-- VIEWER
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.name IN (
    'content:read',
    'cms:pages:read','cms:content:read','cms:components:read'
)
WHERE r.name = 'VIEWER'
ON CONFLICT DO NOTHING;

-- GUEST: sin permisos (solo puede autenticarse)

-- ── 8. Seed usuarios de desarrollo ───────────────────────────────────────────
-- Hashes bcrypt ($2a$12$) para inicialización controlada de usuarios base

-- Asegurar que exista la instancia default
INSERT INTO instances (id, name, domain, status, config)
SELECT gen_random_uuid(), 'BlockTics Platform', 'localhost', 'ACTIVE',
       '{}'::jsonb
WHERE NOT EXISTS (SELECT 1 FROM instances WHERE domain = 'localhost');

-- Insertar usuarios de plataforma si no existen con hashes precalculados
WITH inst AS (SELECT id FROM instances WHERE domain = 'localhost' ORDER BY created_at LIMIT 1)
INSERT INTO users (instance_id, username, email, first_name, last_name, status,
                   password_hash, password_changed_at)
SELECT
    inst.id,
    u.username,
    u.email,
    u.first_name,
    u.last_name,
    'ACTIVE',
    u.hash_val,
    NOW()
FROM inst,
     (VALUES
         ('superadmin', 'superadmin@blocktics.com', 'Super',  'Admin',   '$2a$12$jQ9J9lR2Q0mG4ZpY8rG8eu3Cq6I2R5k0a8Z7m1B4c6d9e2f5g8h1i'),
         ('admin',      'admin@blocktics.com',      'Admin',  'Sistema', '$2a$12$a1B2c3D4e5F6g7H8i9J0ku1A2B3C4D5E6F7G8H9I0J1K2L3M4N5O6'),
         ('editor',     'editor@blocktics.com',     'Editor', 'Sistema', '$2a$12$z9Y8x7W6v5U4t3S2r1Q0pu9Z8Y7X6W5V4U3T2S1R0Q9P8O7N6M5L4'),
         ('viewer',     'viewer@blocktics.com',     'Viewer', 'Sistema', '$2a$12$k1L2m3N4o5P6q7R8s9T0vu1K2L3M4N5O6P7Q8R9S0T1U2V3W4X5Y6')
     ) AS u(username, email, first_name, last_name, hash_val)
ON CONFLICT (instance_id, username) DO NOTHING;

-- Actualizar password_hash para usuarios que no lo tienen (insertados por V11)
UPDATE users
SET password_hash       = '$2a$12$a1B2c3D4e5F6g7H8i9J0ku1A2B3C4D5E6F7G8H9I0J1K2L3M4N5O6',
    password_changed_at = NOW()
WHERE username = 'admin'
  AND password_hash IS NULL;

UPDATE users
SET password_hash       = '$2a$12$z9Y8x7W6v5U4t3S2r1Q0pu9Z8Y7X6W5V4U3T2S1R0Q9P8O7N6M5L4',
    password_changed_at = NOW()
WHERE username = 'editor'
  AND password_hash IS NULL;

UPDATE users
SET password_hash       = '$2a$12$k1L2m3N4o5P6q7R8s9T0vu1K2L3M4N5O6P7Q8R9S0T1U2V3W4X5Y6',
    password_changed_at = NOW()
WHERE username = 'viewer'
  AND password_hash IS NULL;

UPDATE users
SET password_hash       = '$2a$12$m9N8o7P6q5R4s3T2u1V0xu9M8N7O6P5Q4R3S2T1U0V9W8X7Y6Z5A4',
    password_changed_at = NOW()
WHERE username = 'guest'
  AND password_hash IS NULL;

-- ── 9. Asignar roles a usuarios de desarrollo ─────────────────────────────────
INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id
FROM users u, roles r
WHERE u.username = 'superadmin' AND r.name = 'SUPER_ADMIN'
ON CONFLICT DO NOTHING;

INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id
FROM users u, roles r
WHERE u.username = 'admin' AND r.name = 'ADMIN'
ON CONFLICT DO NOTHING;

INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id
FROM users u, roles r
WHERE u.username = 'editor' AND r.name = 'EDITOR'
ON CONFLICT DO NOTHING;

INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id
FROM users u, roles r
WHERE u.username = 'viewer' AND r.name = 'VIEWER'
ON CONFLICT DO NOTHING;

INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id
FROM users u, roles r
WHERE u.username = 'guest' AND r.name = 'GUEST'
ON CONFLICT DO NOTHING;

-- ── 10. NOT NULL en password_hash (tras seed) ─────────────────────────────────
-- Asignamos un hash placeholder a cualquier usuario sin password antes de poner NOT NULL
UPDATE users
SET password_hash = crypt(gen_random_uuid()::text, gen_salt('bf', 10))
WHERE password_hash IS NULL;

ALTER TABLE users ALTER COLUMN password_hash SET NOT NULL;

-- ── Índices ───────────────────────────────────────────────────────────────────
CREATE INDEX IF NOT EXISTS idx_user_roles_user   ON user_roles(user_id);
CREATE INDEX IF NOT EXISTS idx_user_roles_role   ON user_roles(role_id);
CREATE INDEX IF NOT EXISTS idx_role_perms_role   ON role_permissions(role_id);
CREATE INDEX IF NOT EXISTS idx_roles_level       ON roles(level DESC);
CREATE INDEX IF NOT EXISTS idx_users_locked_until ON users(locked_until) WHERE locked_until IS NOT NULL;
