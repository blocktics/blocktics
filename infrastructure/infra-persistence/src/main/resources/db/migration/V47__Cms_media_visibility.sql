-- Control de visibilidad y permisos por archivo en Documentos y Multimedia (ADR-0057 / ADR-0059)
-- PUBLIC        = accesible sin sesión (páginas públicas, catálogos)
-- AUTHENTICATED = solo usuarios autenticados de la misma instancia
-- RESTRICTED    = solo usuarios con el permiso indicado (required_permission) en el sitio/instancia

ALTER TABLE cms_media
    ADD COLUMN IF NOT EXISTS visibility          VARCHAR(20) NOT NULL DEFAULT 'PUBLIC',
    ADD COLUMN IF NOT EXISTS required_permission VARCHAR(120);

CREATE INDEX IF NOT EXISTS idx_cms_media_storage_path
    ON cms_media(storage_path);
