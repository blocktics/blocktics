-- V10__Core_components_initialization.sql
-- Componentes core del Platform Core (Modular Monolith)
-- Solo componentes relevantes a la arquitectura actual

INSERT INTO components (
    id, instance_id, code, name, description, type, category, version,
    is_enabled, is_required, config, dependencies, metadata
) VALUES
    -- Auth & Security
    (gen_random_uuid(), NULL, 'auth-core',      'Authentication Core',  'JWT, MFA, lockout, sesiones',              'CORE_BASIC',    'SECURITY', '1.0.0', true,  true,  '{"mfa": false, "lockout_minutes": 15}', '[]'::jsonb,              '{"priority": 1}'::jsonb),
    (gen_random_uuid(), NULL, 'permissions',    'Permissions System',   'Roles, ACL, resolución por tenant',        'CORE_BASIC',    'SECURITY', '1.0.0', true,  true,  '{"hierarchical": true}',               '["auth-core"]'::jsonb,   '{"priority": 2}'::jsonb),

    -- Users
    (gen_random_uuid(), NULL, 'user-management','User Management',      'CRUD de usuarios, perfiles, dispositivos', 'CORE_BASIC',    'USER',     '1.0.0', true,  true,  '{}',                                   '["auth-core"]'::jsonb,   '{"priority": 3}'::jsonb),

    -- App Platform
    (gen_random_uuid(), NULL, 'app-registry',   'App Registry',         'Descubrimiento de PlatformApp beans',      'CORE_BASIC',    'PLATFORM', '1.0.0', true,  true,  '{}',                                   '[]'::jsonb,              '{"priority": 4}'::jsonb),
    (gen_random_uuid(), NULL, 'app-lifecycle',  'App Lifecycle',        'Install / enable / disable de apps',       'CORE_BASIC',    'PLATFORM', '1.0.0', true,  true,  '{}',                                   '["app-registry"]'::jsonb,'{"priority": 5}'::jsonb),

    -- CMS App (bundled)
    (gen_random_uuid(), NULL, 'cms',            'CMS',                  'Páginas, contenido, componentes, sitios',  'MODULE',        'CONTENT',  '1.0.0', true,  false, '{}',                                   '["user-management"]'::jsonb, '{"priority": 10}'::jsonb),

    -- Observability (optional)
    (gen_random_uuid(), NULL, 'monitoring',     'System Monitoring',    'Health checks y métricas via Actuator',    'CORE_OPTIONAL', 'SYSTEM',   '1.0.0', true,  false, '{"endpoint": "/actuator/health"}',     '[]'::jsonb,              '{"priority": 20}'::jsonb)

ON CONFLICT (instance_id, organization_id, site_id, code) DO NOTHING;
