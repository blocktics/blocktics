-- Objetos «por sitio»: cada registro pertenece al sitio donde se creó (columna site_id de la tabla obj_*).
-- Los widgets públicos muestran solo los del sitio que se está viendo y el panel filtra por el sitio activo.
ALTER TABLE object_definitions ADD COLUMN IF NOT EXISTS site_scoped BOOLEAN NOT NULL DEFAULT FALSE;
