-- Las páginas se diseñan con secciones: se retiran las plantillas de página. Las de sitio (type = 'SITE') siguen en la tabla.
-- Las páginas creadas con una plantilla conservan su diseño, porque se copió en pages.layout_data al crearlas.

UPDATE pages SET template_id = NULL
WHERE template_id IN (SELECT id FROM templates WHERE type = 'PAGE');

UPDATE page_types SET default_template_id = NULL
WHERE default_template_id IN (SELECT id FROM templates WHERE type = 'PAGE');

DELETE FROM templates WHERE type = 'PAGE';
