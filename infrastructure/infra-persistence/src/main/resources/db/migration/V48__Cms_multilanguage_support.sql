-- Soporte nativo multi-idioma (i18n) en app-cms (Sitios, Páginas y Contenidos)

ALTER TABLE sites
    ADD COLUMN IF NOT EXISTS supported_locales VARCHAR(255) NOT NULL DEFAULT 'es';

CREATE TABLE IF NOT EXISTS page_translations (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID         NOT NULL,
    page_id     UUID         NOT NULL REFERENCES pages(id) ON DELETE CASCADE,
    locale      VARCHAR(16)  NOT NULL,
    title       VARCHAR(255) NOT NULL,
    description TEXT,
    layout_data TEXT,
    seo_data    TEXT,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    created_by  UUID,
    updated_by  UUID,
    version     BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_page_translation_locale UNIQUE (page_id, locale)
);
CREATE INDEX IF NOT EXISTS idx_page_translations_page ON page_translations (page_id, locale);
CREATE INDEX IF NOT EXISTS idx_page_translations_inst ON page_translations (instance_id);

CREATE TABLE IF NOT EXISTS content_translations (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID         NOT NULL,
    content_id  UUID         NOT NULL REFERENCES contents(id) ON DELETE CASCADE,
    locale      VARCHAR(16)  NOT NULL,
    title       VARCHAR(255) NOT NULL,
    summary     TEXT,
    body        TEXT,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    created_by  UUID,
    updated_by  UUID,
    version     BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_content_translation_locale UNIQUE (content_id, locale)
);
CREATE INDEX IF NOT EXISTS idx_content_translations_content ON content_translations (content_id, locale);
CREATE INDEX IF NOT EXISTS idx_content_translations_inst ON content_translations (instance_id);
