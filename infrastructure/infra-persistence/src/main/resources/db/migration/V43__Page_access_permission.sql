-- ADR-0057 fase 3: permiso que exige una página privada (en el sitio de la página).
-- NULL = cualquier usuario con sesión, como hasta ahora.
ALTER TABLE pages ADD COLUMN IF NOT EXISTS access_permission VARCHAR(150);
