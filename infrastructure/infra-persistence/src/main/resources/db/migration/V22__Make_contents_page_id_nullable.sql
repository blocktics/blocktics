-- V22: Permitir contenidos independientes de página y compatibilidad con columna legacy content
ALTER TABLE contents ALTER COLUMN page_id DROP NOT NULL;
ALTER TABLE contents ALTER COLUMN content DROP NOT NULL;
