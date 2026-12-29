-- Vista de gestión de cada objeto en el panel (capa 2): modo de lista (tarjetas, tablero, tabla), campos que se
-- muestran, interruptores rápidos, filtros por fecha, secciones del formulario, etiquetas y entrada en el menú.
ALTER TABLE object_definitions ADD COLUMN IF NOT EXISTS admin_view JSONB NOT NULL DEFAULT '{}'::jsonb;
