-- V32__Default_web_content_structure_and_template.sql
-- Garantiza que toda instancia cuente con la Estructura Global por defecto ("Contenido Básico":
-- Título [requerido], Descripción [optativa] y Contenido HTML [requerido]) junto con su
-- Plantilla de visualización por defecto, y migra los contenidos existentes que no tenían
-- estructura/plantilla asignada.

DO $$
DECLARE
    inst RECORD;
    v_structure_id UUID;
    v_template_id  UUID;
    v_fields JSONB := '[
        {
            "name": "titulo",
            "label": "Título",
            "type": "text",
            "required": true,
            "placeholder": "Título principal del contenido"
        },
        {
            "name": "descripcion",
            "label": "Descripción",
            "type": "textarea",
            "required": false,
            "placeholder": "Descripción breve (opcional)"
        },
        {
            "name": "contenido_html",
            "label": "Contenido HTML",
            "type": "richtext",
            "required": true,
            "placeholder": "Contenido principal en HTML"
        }
    ]'::jsonb;
    v_template_body TEXT := E'<article class="space-y-4">\n  <h2 class="text-2xl font-bold text-slate-900">{{titulo}}</h2>\n  {{#if descripcion}}\n  <p class="text-base text-slate-600 italic border-l-4 border-indigo-500 pl-4 py-1">{{descripcion}}</p>\n  {{/if}}\n  <div class="prose prose-slate max-w-none">\n    {{{contenido_html}}}\n  </div>\n</article>';
BEGIN
    FOR inst IN SELECT id FROM instances LOOP
        -- 1. Crear o recuperar Estructura Global por defecto para la instancia
        SELECT id INTO v_structure_id
        FROM content_structures
        WHERE instance_id = inst.id
          AND site_id IS NULL
          AND code = 'contenido-basico'
        LIMIT 1;

        IF v_structure_id IS NULL THEN
            INSERT INTO content_structures (
                id, instance_id, site_id, name, code, description, fields, is_active, created_at, updated_at, version
            ) VALUES (
                gen_random_uuid(),
                inst.id,
                NULL,
                'Contenido Básico',
                'contenido-basico',
                'Estructura global por defecto con Título, Descripción (optativa) y Contenido HTML.',
                v_fields,
                TRUE,
                NOW(),
                NOW(),
                0
            )
            RETURNING id INTO v_structure_id;
        END IF;

        -- 2. Crear o recuperar Plantilla Global por defecto asociada a la estructura
        SELECT id INTO v_template_id
        FROM content_templates
        WHERE instance_id = inst.id
          AND code = 'contenido-basico-default'
        LIMIT 1;

        IF v_template_id IS NULL THEN
            INSERT INTO content_templates (
                id, instance_id, site_id, structure_id, name, code, description, template_body, is_default, is_active, created_at, updated_at, version
            ) VALUES (
                gen_random_uuid(),
                inst.id,
                NULL,
                v_structure_id,
                'Contenido Básico — Predeterminada',
                'contenido-basico-default',
                'Plantilla global por defecto para la estructura Contenido Básico.',
                v_template_body,
                TRUE,
                TRUE,
                NOW(),
                NOW(),
                0
            )
            RETURNING id INTO v_template_id;
        END IF;

        -- 3. Migrar todos los contenidos existentes de la instancia que aún no tienen estructura
        UPDATE contents
        SET structure_id = v_structure_id,
            template_id  = COALESCE(template_id, v_template_id),
            data         = CASE
                               WHEN data IS NULL OR data = '{}'::jsonb THEN
                                   jsonb_build_object(
                                       'titulo', COALESCE(title, ''),
                                       'descripcion', COALESCE(excerpt, ''),
                                       'contenido_html', COALESCE(body, '')
                                   )
                               ELSE data
                           END
        WHERE instance_id = inst.id
          AND structure_id IS NULL;

        -- 4. Asegurar template_id en contenidos que tenían estructura pero no plantilla
        UPDATE contents c
        SET template_id = v_template_id
        WHERE c.instance_id = inst.id
          AND c.structure_id = v_structure_id
          AND c.template_id IS NULL;
    END LOOP;
END $$;
