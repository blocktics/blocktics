-- Flyway Migration: V6__Users_table.sql
-- Tabla de usuarios nativos (sin Keycloak)

CREATE TABLE users (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID NOT NULL REFERENCES instances(id) ON DELETE CASCADE,
    organization_id UUID REFERENCES organizations(id) ON DELETE SET NULL,
    username VARCHAR(255) NOT NULL,
    email VARCHAR(255) NOT NULL,
    first_name VARCHAR(255),
    last_name VARCHAR(255),
    locale VARCHAR(10) DEFAULT 'es',
    timezone VARCHAR(50),
    status VARCHAR(50) NOT NULL DEFAULT 'ACTIVE', -- ACTIVE, INACTIVE, SUSPENDED
    profile_data JSONB, -- Datos adicionales del perfil
    preferences JSONB, -- Preferencias del usuario
    last_login_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT users_instance_username_unique UNIQUE (instance_id, username)
);

CREATE INDEX idx_users_instance ON users(instance_id);
CREATE INDEX idx_users_organization ON users(organization_id);
CREATE INDEX idx_users_email ON users(email);
CREATE INDEX idx_users_status ON users(status);
CREATE INDEX idx_users_username ON users(username);
CREATE INDEX idx_users_profile_data_gin ON users USING GIN (profile_data);
CREATE INDEX idx_users_preferences_gin ON users USING GIN (preferences);

