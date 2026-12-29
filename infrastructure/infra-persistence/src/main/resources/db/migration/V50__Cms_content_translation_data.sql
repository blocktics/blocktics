-- Traducción de contenidos estructurados: los campos de la estructura (data) por idioma.
-- Si es NULL, el contenido traducido usa los datos del idioma base.
ALTER TABLE content_translations
    ADD COLUMN IF NOT EXISTS data JSONB;
