-- Biblioteca de medios del CMS (ADR-0056 fase 3, primera implementación de ADR-0035).
-- Los archivos se guardan en disco (blocktics.media.dir) y se sirven en /cms/media/**;
-- esta tabla guarda sus metadatos. Un medio sin site_id es compartido por todos los sitios de la instancia.

CREATE TABLE IF NOT EXISTS cms_media (
    id            UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id   UUID         NOT NULL REFERENCES instances(id) ON DELETE CASCADE,
    site_id       UUID         REFERENCES sites(id) ON DELETE SET NULL,
    file_name     VARCHAR(255) NOT NULL,
    storage_path  VARCHAR(500) NOT NULL,
    url           VARCHAR(500) NOT NULL,
    mime_type     VARCHAR(100) NOT NULL,
    size_bytes    BIGINT       NOT NULL,
    width         INTEGER,
    height        INTEGER,
    alt_text      VARCHAR(300),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    created_by    UUID,
    updated_by    UUID,
    version       BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_cms_media_url UNIQUE (url)
);

CREATE INDEX IF NOT EXISTS idx_cms_media_instance_site ON cms_media(instance_id, site_id, created_at DESC);

COMMENT ON TABLE cms_media IS 'Imágenes subidas desde el panel (biblioteca de medios del CMS).';
