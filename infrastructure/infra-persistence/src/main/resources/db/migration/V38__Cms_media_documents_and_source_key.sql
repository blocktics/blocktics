-- Extensión de la biblioteca de medios a Documentos y Multimedia (ADR-0035 / ADR-0056)
-- y soporte de importación idempotente desde Site Initializer.

ALTER TABLE cms_media
    ADD COLUMN IF NOT EXISTS media_type      VARCHAR(20) NOT NULL DEFAULT 'IMAGE',
    ADD COLUMN IF NOT EXISTS source_key      VARCHAR(255),
    ADD COLUMN IF NOT EXISTS checksum_sha256 VARCHAR(64);

CREATE INDEX IF NOT EXISTS idx_cms_media_instance_type
    ON cms_media(instance_id, media_type, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_cms_media_source_key
    ON cms_media(instance_id, source_key);

COMMENT ON TABLE cms_media IS 'Documentos y archivos multimedia del CMS (imágenes y documentos).';
