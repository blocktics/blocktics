-- Flyway Migration: V7__Encrypted_fields_table.sql
-- Tabla para almacenar campos encriptados con Envelope Encryption

CREATE TABLE encrypted_fields (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    entity_type VARCHAR(100) NOT NULL, -- CONTENT, USER, KEYCLOAK_CONFIGURATION, etc.
    entity_id UUID NOT NULL, -- ID de la entidad
    field_name VARCHAR(100) NOT NULL, -- Nombre del campo encriptado
    encrypted_value BYTEA NOT NULL, -- Valor encriptado
    encrypted_dek BYTEA NOT NULL, -- DEK encriptado con KEK
    algorithm VARCHAR(50) NOT NULL DEFAULT 'AES-256-GCM', -- Algoritmo usado
    iv BYTEA NOT NULL, -- Initialization Vector (único por registro)
    key_id VARCHAR(255), -- ID de la clave maestra (KEK) usada
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT encrypted_fields_unique UNIQUE (entity_type, entity_id, field_name)
);

CREATE INDEX idx_encrypted_fields_entity ON encrypted_fields(entity_type, entity_id);
CREATE INDEX idx_encrypted_fields_field ON encrypted_fields(field_name);
CREATE INDEX idx_encrypted_fields_key_id ON encrypted_fields(key_id);

