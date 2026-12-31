-- La tarjeta de contacto escribe sus rótulos en el idioma de la página ({{labels.…}}) y no siempre en español.
-- En las plantillas que ya cambió cada instalación solo se sustituyen los rótulos originales que conserven.

UPDATE content_templates
SET template_body = replace(replace(replace(replace(template_body,
        '>Teléfono:</dt>', '>{{labels.phone}}</dt>'),
        '>Email:</dt>', '>{{labels.email}}</dt>'),
        '>Horario:</dt>', '>{{labels.hours}}</dt>'),
        '>Dirección:</dt>', '>{{labels.address}}</dt>')
WHERE code = 'tarjeta-contacto-default';
