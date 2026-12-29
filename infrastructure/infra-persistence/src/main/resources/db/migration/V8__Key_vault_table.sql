-- Flyway Migration: V8__Key_vault_table.sql
-- Tabla para almacenar claves maestras (KEK) encriptadas

CREATE TABLE key_vault (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    key_id VARCHAR(255) UNIQUE NOT NULL, -- ID único de la clave maestra
    encrypted_key BYTEA NOT NULL, -- Clave encriptada con clave raíz (de variable de entorno)
    algorithm VARCHAR(50) NOT NULL DEFAULT 'AES-256', -- Algoritmo usado para encriptar la clave
    is_active BOOLEAN NOT NULL DEFAULT false, -- Solo una clave activa
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    rotated_at TIMESTAMP, -- Fecha de última rotación
    metadata JSONB, -- Metadatos adicionales de la clave
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT key_vault_key_id_unique UNIQUE (key_id)
);

CREATE INDEX idx_key_vault_active ON key_vault(is_active);
CREATE INDEX idx_key_vault_key_id ON key_vault(key_id);

-- Trigger para asegurar solo una clave activa
CREATE OR REPLACE FUNCTION ensure_single_active_key()
RETURNS TRIGGER AS $$
BEGIN
    IF NEW.is_active = true THEN
        UPDATE key_vault
        SET is_active = false
        WHERE key_id != NEW.key_id
          AND is_active = true;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trigger_single_active_key
    BEFORE INSERT OR UPDATE ON key_vault
    FOR EACH ROW
    EXECUTE FUNCTION ensure_single_active_key();

