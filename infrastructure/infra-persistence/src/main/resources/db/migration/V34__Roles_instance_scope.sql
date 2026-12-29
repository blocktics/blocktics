-- Flyway Migration: V34__Roles_instance_scope.sql
-- Roles por instancia (multi-tenant).
--   instance_id NULL     → rol global (los 7 roles del sistema; visibles en todas las instancias)
--   instance_id NOT NULL → rol personalizado de esa instancia (solo visible y asignable allí)
-- Unicidad de nombre:
--   - entre roles globales: único
--   - dentro de una instancia: único
--   - un rol de instancia no puede repetir el nombre de un rol global (lo valida la aplicación)

ALTER TABLE roles
    ADD COLUMN IF NOT EXISTS instance_id UUID REFERENCES instances(id) ON DELETE CASCADE;

ALTER TABLE roles DROP CONSTRAINT IF EXISTS roles_name_key;

CREATE UNIQUE INDEX IF NOT EXISTS ux_roles_global_name
    ON roles (name) WHERE instance_id IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS ux_roles_instance_name
    ON roles (instance_id, name) WHERE instance_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS ix_roles_instance_id ON roles (instance_id);
