-- Flyway Migration: V11__Default_users_initialization.sql
-- Creación de usuarios por defecto para desarrollo y testing
-- Usuarios nativos sin dependencia de Keycloak

-- Si no existe ninguna instancia, creamos una por defecto
INSERT INTO instances (id, name, domain, status, config)
SELECT gen_random_uuid(), 'Default Instance', 'localhost', 'ACTIVE',
       '{"theme": "default"}'::jsonb
WHERE NOT EXISTS (SELECT 1 FROM instances LIMIT 1);

WITH default_instance AS (
    SELECT id FROM instances
    ORDER BY created_at ASC
    LIMIT 1
)
INSERT INTO users (
    id, instance_id, username, email, first_name, last_name,
    locale, timezone, status, profile_data, preferences
) VALUES
    -- Usuario Administrador
    (gen_random_uuid(),
     (SELECT id FROM default_instance),
     'admin',
     'admin@blocktics.com',
     'Administrador',
     'Sistema',
     'es',
     'Europe/Madrid',
     'ACTIVE',
     '{"department": "IT", "position": "System Administrator", "roles": ["admin"]}'::jsonb,
     '{"theme": "dark", "language": "es", "notifications": {"email": true, "push": true}}'::jsonb),

    -- Usuario Guest/Invitado
    (gen_random_uuid(),
     (SELECT id FROM default_instance),
     'guest',
     'guest@blocktics.com',
     'Usuario',
     'Invitado',
     'es',
     'Europe/Madrid',
     'ACTIVE',
     '{"department": "General", "position": "Guest User", "roles": ["guest"]}'::jsonb,
     '{"theme": "light", "language": "es", "notifications": {"email": false, "push": false}}'::jsonb),

    -- Usuario Editor
    (gen_random_uuid(),
     (SELECT id FROM default_instance),
     'editor',
     'editor@blocktics.com',
     'Editor',
     'Sistema',
     'es',
     'Europe/Madrid',
     'ACTIVE',
     '{"department": "Content", "position": "Content Editor", "roles": ["editor"]}'::jsonb,
     '{"theme": "auto", "language": "es", "notifications": {"email": true, "push": false}}'::jsonb),

    -- Usuario Viewer/Solo Lectura
    (gen_random_uuid(),
     (SELECT id FROM default_instance),
     'viewer',
     'viewer@blocktics.com',
     'Usuario',
     'Solo Lectura',
     'es',
     'Europe/Madrid',
     'ACTIVE',
     '{"department": "General", "position": "Read-Only User", "roles": ["viewer"]}'::jsonb,
     '{"theme": "light", "language": "es", "notifications": {"email": false, "push": false}}'::jsonb)

ON CONFLICT (instance_id, username) DO NOTHING;

-- Insertar organización por defecto si no existe
INSERT INTO organizations (id, instance_id, code, name, description, type, status, config)
SELECT gen_random_uuid(),
       (SELECT id FROM instances ORDER BY created_at ASC LIMIT 1),
       'default-org', 'Default Organization', 'Organización por defecto', 'STANDARD', 'ACTIVE',
       '{"domain": "blocktics.com", "maxUsers": 100}'::jsonb
WHERE NOT EXISTS (SELECT 1 FROM organizations WHERE code = 'default-org');

-- Actualizar la organización de los usuarios por defecto
UPDATE users
SET organization_id = (SELECT id FROM organizations WHERE code = 'default-org')
WHERE organization_id IS NULL
  AND username IN ('admin', 'guest', 'editor', 'viewer');

-- Logs para verificar la inserción
DO $$
DECLARE
    user_count INTEGER;
BEGIN
    SELECT COUNT(*) INTO user_count FROM users WHERE username IN ('admin', 'guest', 'editor', 'viewer');
    RAISE NOTICE 'Usuarios por defecto creados: %', user_count;
END $$;
