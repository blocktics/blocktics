-- V35__Editorial_web_content_structures_and_templates.sql
-- Registra las 6 Estructuras y Plantillas Globales de Contenido Web para bloques editoriales/comerciales
-- (Hero / Banner Principal, Bento de Beneficios y Métricas, Sección Destacada 50/50,
-- Planes y Comparativa, Preguntas Frecuentes (FAQ) y Tarjeta de Contacto / CTA)
-- en todas las instancias existentes (idempotente).

DO $$
DECLARE
    inst RECORD;
    v_sid UUID;
    v_tid UUID;
    rec RECORD;
BEGIN
    FOR inst IN SELECT id FROM instances LOOP
        FOR rec IN
            SELECT * FROM (VALUES
                (
                    'hero-banner',
                    'Hero / Banner Principal',
                    'Banner destacado con imagen de fondo opcional, badge, título, subtítulo y hasta dos botones CTA.',
                    '[
                        {"name":"etiqueta","label":"Etiqueta superior (badge)","type":"text","required":false,"placeholder":"Plataforma Modular"},
                        {"name":"titulo","label":"Título principal","type":"text","required":true,"placeholder":"Lanza portales y apps de negocio en semanas"},
                        {"name":"subtitulo","label":"Subtítulo","type":"textarea","required":false,"placeholder":"Descripción breve de tu propuesta de valor"},
                        {"name":"imagen_fondo","label":"Imagen de fondo (opcional)","type":"image","required":false,"placeholder":"/cms/blocktics-site/hero-blocktics.png"},
                        {"name":"cta_principal_texto","label":"Botón principal — Texto","type":"text","required":false,"placeholder":"Solicitar Demo"},
                        {"name":"cta_principal_url","label":"Botón principal — URL","type":"text","required":false,"placeholder":"/public/sitio/contacto"},
                        {"name":"cta_secundario_texto","label":"Botón secundario — Texto","type":"text","required":false,"placeholder":"Explorar más"},
                        {"name":"cta_secundario_url","label":"Botón secundario — URL","type":"text","required":false,"placeholder":"/public/sitio/servicios"}
                    ]'::jsonb,
                    'hero-banner-default',
                    'Hero / Banner — Predeterminada',
                    'Plantilla global por defecto para Hero / Banner Principal.',
                    $tpl_hero$<section class="relative overflow-hidden rounded-3xl bg-gradient-to-br from-slate-950 via-slate-900 to-slate-950 text-white px-7 sm:px-12 py-16 sm:py-24 shadow-xl ring-1 ring-white/10">
  {{#if imagen_fondo}}
  <img src="{{imagen_fondo}}" alt="" class="absolute inset-0 w-full h-full object-cover opacity-50 scale-105" aria-hidden="true"/>
  <div class="absolute inset-0 bg-gradient-to-r from-slate-950/92 via-slate-950/75 to-slate-900/35" aria-hidden="true"></div>
  {{/if}}
  <div class="relative z-10 max-w-3xl">
    {{#if etiqueta}}
    <span class="inline-flex items-center gap-2 px-3.5 py-1.5 rounded-full text-xs font-semibold bg-white/10 text-white border border-white/15 backdrop-blur-md mb-6">
      <span class="w-2 h-2 rounded-full bg-brand-400"></span>
      {{etiqueta}}
    </span>
    {{/if}}
    <h1 class="text-3xl sm:text-5xl lg:text-6xl font-extrabold tracking-tight leading-[1.08]">{{titulo}}</h1>
    {{#if subtitulo}}
    <p class="mt-5 text-base sm:text-lg text-slate-200/90 leading-relaxed max-w-2xl">{{subtitulo}}</p>
    {{/if}}
    <div class="mt-9 flex flex-wrap items-center gap-3.5">
      {{#if cta_principal_url}}
      <a href="{{cta_principal_url}}" class="inline-flex items-center gap-2 px-6 py-3.5 rounded-xl bg-brand-600 hover:bg-brand-700 text-white font-semibold text-sm shadow-lg shadow-brand-600/25 hover:-translate-y-0.5 transition-all">
        <span>{{#if cta_principal_texto}}{{cta_principal_texto}}{{else}}Conocer más{{/if}}</span>
        <span aria-hidden="true">→</span>
      </a>
      {{/if}}
      {{#if cta_secundario_url}}
      <a href="{{cta_secundario_url}}" class="inline-flex items-center px-6 py-3.5 rounded-xl bg-white/10 hover:bg-white/20 text-white font-semibold text-sm border border-white/20 backdrop-blur-md transition-all">
        {{#if cta_secundario_texto}}{{cta_secundario_texto}}{{else}}Ver más{{/if}}
      </a>
      {{/if}}
    </div>
  </div>
</section>$tpl_hero$
                ),
                (
                    'bento-beneficios',
                    'Bento de Beneficios y Métricas',
                    'Grilla adaptable de tarjetas con indicadores destacados, títulos y propuesta de valor.',
                    '[
                        {"name":"etiqueta","label":"Etiqueta superior","type":"text","required":false,"placeholder":"Ventaja competitiva"},
                        {"name":"titulo","label":"Título de sección","type":"text","required":true,"placeholder":"Diseñado para resultados reales"},
                        {"name":"subtitulo","label":"Subtítulo (opcional)","type":"textarea","required":false},
                        {"name":"beneficios","label":"Tarjetas de beneficios / métricas","type":"repeatable","required":true,"fields":[
                            {"name":"metrica","label":"Métrica / Indicador","type":"text","required":false,"placeholder":"99%"},
                            {"name":"titulo","label":"Título","type":"text","required":true,"placeholder":"Atención experta"},
                            {"name":"descripcion","label":"Descripción","type":"textarea","required":false,"placeholder":"Acompañamiento personalizado en cada paso."}
                        ]}
                    ]'::jsonb,
                    'bento-beneficios-default',
                    'Bento de Beneficios — Predeterminada',
                    'Plantilla global por defecto para Bento de Beneficios y Métricas.',
                    $tpl_bento$<section class="space-y-6">
  <div class="max-w-2xl">
    {{#if etiqueta}}
    <span class="inline-flex items-center px-3 py-1 rounded-full text-xs font-bold uppercase tracking-wider bg-brand-50 text-brand-700 mb-3">{{etiqueta}}</span>
    {{/if}}
    {{#if titulo}}
    <h2 class="text-2xl sm:text-3xl font-extrabold text-slate-900 tracking-tight">{{titulo}}</h2>
    {{/if}}
    {{#if subtitulo}}
    <p class="mt-2 text-sm sm:text-base text-slate-600">{{subtitulo}}</p>
    {{/if}}
  </div>
  <div class="grid grid-cols-1 md:grid-cols-3 gap-5">
    {{#each beneficios}}
    <div class="group relative overflow-hidden bg-white border border-slate-200/80 rounded-2xl p-6 shadow-xs hover:shadow-lg hover:-translate-y-0.5 transition-all">
      <div class="absolute inset-x-0 top-0 h-1 bg-gradient-to-r from-brand-600 to-brand-400"></div>
      {{#if metrica}}
      <p class="text-3xl font-extrabold text-brand-600 tracking-tight mb-2">{{metrica}}</p>
      {{/if}}
      <h3 class="text-base font-bold text-slate-900">{{titulo}}</h3>
      {{#if descripcion}}
      <p class="mt-2 text-sm text-slate-600 leading-relaxed">{{descripcion}}</p>
      {{/if}}
    </div>
    {{/each}}
  </div>
</section>$tpl_bento$
                ),
                (
                    'seccion-destacada',
                    'Sección Destacada 50/50',
                    'Bloque editorial con imagen a izquierda o derecha, lista de puntos clave y botón CTA.',
                    '[
                        {"name":"etiqueta","label":"Etiqueta superior","type":"text","required":false,"placeholder":"Arquitectura Core + SDK"},
                        {"name":"titulo","label":"Título","type":"text","required":true,"placeholder":"Construye tu vertical sin duplicar el núcleo"},
                        {"name":"descripcion","label":"Descripción","type":"textarea","required":false,"placeholder":"Explica la propuesta de valor en 2 o 3 líneas."},
                        {"name":"imagen_url","label":"Imagen destacada","type":"image","required":false,"placeholder":"/cms/blocktics-site/architecture-sdk.png"},
                        {"name":"imagen_alt","label":"Texto alternativo de imagen","type":"text","required":false,"placeholder":"Vista destacada"},
                        {"name":"imagen_a_la_derecha","label":"Mostrar imagen a la derecha","type":"boolean","required":false},
                        {"name":"puntos","label":"Lista de beneficios / puntos clave","type":"repeatable","required":false,"fields":[
                            {"name":"texto","label":"Punto clave","type":"text","required":true,"placeholder":"Aislamiento multi-tenant nativo"}
                        ]},
                        {"name":"cta_texto","label":"Texto botón CTA (opcional)","type":"text","required":false,"placeholder":"Explorar más"},
                        {"name":"cta_url","label":"URL botón CTA (opcional)","type":"text","required":false,"placeholder":"/public/sitio/plataforma"}
                    ]'::jsonb,
                    'seccion-destacada-default',
                    'Sección Destacada 50/50 — Predeterminada',
                    'Plantilla global por defecto para Sección Destacada 50/50.',
                    $tpl_split$<section class="group bg-white/95 backdrop-blur-xs border border-slate-200/80 rounded-3xl p-6 sm:p-10 shadow-sm hover:shadow-xl transition-all duration-500">
  <div class="grid grid-cols-1 lg:grid-cols-12 gap-8 lg:gap-12 items-center">
    <div class="lg:col-span-6 {{#if imagen_a_la_derecha}}lg:order-2{{/if}}">
      <div class="relative overflow-hidden rounded-2xl bg-slate-900 aspect-[16/10] shadow-md ring-1 ring-slate-900/5">
        {{#if imagen_url}}
        <img src="{{imagen_url}}" alt="{{imagen_alt}}" class="w-full h-full object-cover group-hover:scale-[1.03] transition-transform duration-700 ease-out" loading="lazy"/>
        {{else}}
        <div class="w-full h-full bg-gradient-to-br from-brand-600 to-slate-900 flex items-center justify-center text-white/80 text-sm font-semibold">Imagen destacada</div>
        {{/if}}
      </div>
    </div>
    <div class="lg:col-span-6 {{#if imagen_a_la_derecha}}lg:order-1{{/if}} space-y-5">
      {{#if etiqueta}}
      <span class="inline-flex items-center gap-2 px-3 py-1 rounded-full text-xs font-bold uppercase tracking-wider bg-brand-50 text-brand-700">
        <span class="w-1.5 h-1.5 rounded-full bg-brand-600"></span>
        {{etiqueta}}
      </span>
      {{/if}}
      {{#if titulo}}
      <h2 class="text-2xl sm:text-3xl font-extrabold text-slate-900 tracking-tight leading-tight">{{titulo}}</h2>
      {{/if}}
      {{#if descripcion}}
      <p class="text-sm sm:text-base text-slate-600 leading-relaxed">{{descripcion}}</p>
      {{/if}}
      <ul class="space-y-2.5 pt-1">
        {{#each puntos}}
        <li class="flex items-start gap-2.5 text-sm text-slate-700">
          <span class="mt-0.5 inline-flex items-center justify-center w-5 h-5 rounded-full bg-brand-50 text-brand-600 shrink-0 text-xs font-bold">✓</span>
          <span>{{texto}}</span>
        </li>
        {{/each}}
      </ul>
      {{#if cta_url}}
      <div class="pt-2">
        <a href="{{cta_url}}" class="inline-flex items-center gap-2 px-5 py-2.5 rounded-xl bg-brand-600 hover:bg-brand-700 text-white text-sm font-semibold shadow-sm hover:shadow-md hover:-translate-y-0.5 transition-all">
          <span>{{#if cta_texto}}{{cta_texto}}{{else}}Ver más{{/if}}</span>
          <span aria-hidden="true">→</span>
        </a>
      </div>
      {{/if}}
    </div>
  </div>
</section>$tpl_split$
                ),
                (
                    'planes-comparativa',
                    'Planes y Comparativa',
                    'Comparativa de planes o modelos de implementación con soporte para resaltar la opción recomendada.',
                    '[
                        {"name":"etiqueta","label":"Etiqueta superior","type":"text","required":false,"placeholder":"Modelos de implementación"},
                        {"name":"titulo","label":"Título","type":"text","required":true,"placeholder":"Elige cómo despegar tu plataforma"},
                        {"name":"subtitulo","label":"Subtítulo","type":"textarea","required":false,"placeholder":"Escala a tu ritmo con planes claros."},
                        {"name":"planes","label":"Planes / Niveles","type":"repeatable","required":true,"fields":[
                            {"name":"nombre","label":"Nombre del plan","type":"text","required":true,"placeholder":"Starter"},
                            {"name":"etiqueta","label":"Badge (ej. Recomendado)","type":"text","required":false,"placeholder":"Rápido"},
                            {"name":"precio","label":"Precio o tiempo","type":"text","required":true,"placeholder":"1 – 2 semanas"},
                            {"name":"descripcion","label":"Descripción breve","type":"textarea","required":false,"placeholder":"Ideal para portales institucionales."},
                            {"name":"destacado","label":"Resaltar como plan recomendado","type":"boolean","required":false},
                            {"name":"caracteristica_1","label":"Característica 1","type":"text","required":false},
                            {"name":"caracteristica_2","label":"Característica 2","type":"text","required":false},
                            {"name":"caracteristica_3","label":"Característica 3","type":"text","required":false},
                            {"name":"caracteristica_4","label":"Característica 4 (opcional)","type":"text","required":false},
                            {"name":"cta_texto","label":"Texto del botón","type":"text","required":false,"placeholder":"Solicitar plan"},
                            {"name":"cta_url","label":"URL del botón","type":"text","required":false,"placeholder":"/public/sitio/contacto"}
                        ]}
                    ]'::jsonb,
                    'planes-comparativa-default',
                    'Planes y Comparativa — Predeterminada',
                    'Plantilla global por defecto para Planes y Comparativa.',
                    $tpl_pricing$<section class="space-y-8">
  <div class="text-center max-w-2xl mx-auto">
    {{#if etiqueta}}
    <span class="inline-flex items-center px-3 py-1 rounded-full text-xs font-bold uppercase tracking-wider bg-brand-50 text-brand-700 mb-3">{{etiqueta}}</span>
    {{/if}}
    {{#if titulo}}
    <h2 class="text-2xl sm:text-4xl font-extrabold text-slate-900 tracking-tight">{{titulo}}</h2>
    {{/if}}
    {{#if subtitulo}}
    <p class="mt-3 text-sm sm:text-base text-slate-600">{{subtitulo}}</p>
    {{/if}}
  </div>
  <div class="grid grid-cols-1 lg:grid-cols-3 gap-6 items-stretch">
    {{#each planes}}
    {{#if destacado}}
    <div class="relative bg-slate-950 text-white rounded-3xl p-7 shadow-xl ring-2 ring-brand-500 hover:-translate-y-1 transition-all duration-300 flex flex-col justify-between">
      <div>
        <div class="flex items-center justify-between gap-2">
          <h3 class="text-lg font-extrabold text-white">{{nombre}}</h3>
          {{#if etiqueta}}<span class="px-2.5 py-0.5 rounded-full text-[11px] font-bold bg-brand-600 text-white">{{etiqueta}}</span>{{/if}}
        </div>
        <p class="mt-4 text-2xl font-extrabold text-white tracking-tight">{{precio}}</p>
        {{#if descripcion}}<p class="mt-2 text-sm text-slate-300">{{descripcion}}</p>{{/if}}
        <ul class="mt-6 space-y-2.5 text-sm text-slate-200">
          {{#if caracteristica_1}}<li class="flex items-start gap-2"><span class="text-brand-400 font-bold">✓</span><span>{{caracteristica_1}}</span></li>{{/if}}
          {{#if caracteristica_2}}<li class="flex items-start gap-2"><span class="text-brand-400 font-bold">✓</span><span>{{caracteristica_2}}</span></li>{{/if}}
          {{#if caracteristica_3}}<li class="flex items-start gap-2"><span class="text-brand-400 font-bold">✓</span><span>{{caracteristica_3}}</span></li>{{/if}}
          {{#if caracteristica_4}}<li class="flex items-start gap-2"><span class="text-brand-400 font-bold">✓</span><span>{{caracteristica_4}}</span></li>{{/if}}
        </ul>
      </div>
      {{#if cta_url}}
      <a href="{{cta_url}}" class="mt-7 inline-flex w-full items-center justify-center px-4 py-3 rounded-xl bg-brand-600 hover:bg-brand-500 text-white text-sm font-semibold shadow-lg shadow-brand-600/30 transition-all">
        {{#if cta_texto}}{{cta_texto}}{{else}}Elegir plan{{/if}}
      </a>
      {{/if}}
    </div>
    {{else}}
    <div class="bg-white border border-slate-200/90 rounded-3xl p-7 shadow-xs hover:shadow-lg hover:-translate-y-1 transition-all duration-300 flex flex-col justify-between">
      <div>
        <div class="flex items-center justify-between gap-2">
          <h3 class="text-lg font-extrabold text-slate-900">{{nombre}}</h3>
          {{#if etiqueta}}<span class="px-2.5 py-0.5 rounded-full text-[11px] font-bold bg-slate-100 text-slate-700">{{etiqueta}}</span>{{/if}}
        </div>
        <p class="mt-4 text-2xl font-extrabold text-slate-900 tracking-tight">{{precio}}</p>
        {{#if descripcion}}<p class="mt-2 text-sm text-slate-600">{{descripcion}}</p>{{/if}}
        <ul class="mt-6 space-y-2.5 text-sm text-slate-700">
          {{#if caracteristica_1}}<li class="flex items-start gap-2"><span class="text-brand-600 font-bold">✓</span><span>{{caracteristica_1}}</span></li>{{/if}}
          {{#if caracteristica_2}}<li class="flex items-start gap-2"><span class="text-brand-600 font-bold">✓</span><span>{{caracteristica_2}}</span></li>{{/if}}
          {{#if caracteristica_3}}<li class="flex items-start gap-2"><span class="text-brand-600 font-bold">✓</span><span>{{caracteristica_3}}</span></li>{{/if}}
          {{#if caracteristica_4}}<li class="flex items-start gap-2"><span class="text-brand-600 font-bold">✓</span><span>{{caracteristica_4}}</span></li>{{/if}}
        </ul>
      </div>
      {{#if cta_url}}
      <a href="{{cta_url}}" class="mt-7 inline-flex w-full items-center justify-center px-4 py-3 rounded-xl border border-slate-300 hover:border-brand-600 hover:text-brand-600 text-slate-800 text-sm font-semibold transition-colors">
        {{#if cta_texto}}{{cta_texto}}{{else}}Elegir plan{{/if}}
      </a>
      {{/if}}
    </div>
    {{/if}}
    {{/each}}
  </div>
</section>$tpl_pricing$
                ),
                (
                    'preguntas-frecuentes',
                    'Preguntas Frecuentes (FAQ)',
                    'Acordeón accesible con HTML nativo (<details>/<summary>) para preguntas y respuestas ilimitadas.',
                    '[
                        {"name":"etiqueta","label":"Etiqueta superior","type":"text","required":false,"placeholder":"Preguntas frecuentes"},
                        {"name":"titulo","label":"Título","type":"text","required":true,"placeholder":"Resolvemos tus dudas"},
                        {"name":"subtitulo","label":"Subtítulo (opcional)","type":"textarea","required":false},
                        {"name":"preguntas","label":"Preguntas y respuestas","type":"repeatable","required":true,"fields":[
                            {"name":"pregunta","label":"Pregunta","type":"text","required":true,"placeholder":"¿Cómo funciona?"},
                            {"name":"respuesta","label":"Respuesta","type":"textarea","required":true,"placeholder":"Explicación clara y directa."}
                        ]}
                    ]'::jsonb,
                    'preguntas-frecuentes-default',
                    'Preguntas Frecuentes — Predeterminada',
                    'Plantilla global por defecto para Preguntas Frecuentes (FAQ).',
                    $tpl_faq$<section class="bg-white/95 border border-slate-200/80 rounded-3xl p-6 sm:p-10 shadow-xs space-y-6">
  <div class="max-w-2xl">
    {{#if etiqueta}}
    <span class="inline-flex items-center px-3 py-1 rounded-full text-xs font-bold uppercase tracking-wider bg-brand-50 text-brand-700 mb-2">{{etiqueta}}</span>
    {{/if}}
    {{#if titulo}}
    <h2 class="text-2xl sm:text-3xl font-extrabold text-slate-900 tracking-tight">{{titulo}}</h2>
    {{/if}}
    {{#if subtitulo}}
    <p class="mt-2 text-sm text-slate-600">{{subtitulo}}</p>
    {{/if}}
  </div>
  <div class="divide-y divide-slate-200/80 border-t border-slate-200/80">
    {{#each preguntas}}
    <details class="group py-4">
      <summary class="w-full flex items-center justify-between gap-4 text-left cursor-pointer list-none">
        <span class="text-base font-bold text-slate-900 group-hover:text-brand-600 transition-colors">{{pregunta}}</span>
        <span class="text-slate-400 group-open:rotate-180 group-open:text-brand-600 transition-transform duration-200 shrink-0 font-bold" aria-hidden="true">▾</span>
      </summary>
      <div class="mt-3 text-sm text-slate-600 leading-relaxed pr-6">{{respuesta}}</div>
    </details>
    {{/each}}
  </div>
</section>$tpl_faq$
                ),
                (
                    'tarjeta-contacto',
                    'Tarjeta de Contacto / CTA',
                    'Bloque reutilizable con horarios, teléfono, correo, dirección y botón CTA.',
                    '[
                        {"name":"titulo","label":"Título","type":"text","required":true,"placeholder":"Contáctanos"},
                        {"name":"subtitulo","label":"Subtítulo","type":"textarea","required":false,"placeholder":"Estamos listos para atenderte."},
                        {"name":"telefono","label":"Teléfono / WhatsApp","type":"phone","required":false,"placeholder":"+57 300 000 0000"},
                        {"name":"correo","label":"Correo electrónico","type":"email","required":false,"placeholder":"contacto@ejemplo.com"},
                        {"name":"horario","label":"Horario de atención","type":"text","required":false,"placeholder":"Lun – Vie: 8:00 a.m. – 6:00 p.m."},
                        {"name":"direccion","label":"Dirección","type":"text","required":false,"placeholder":"Consultorio 302"},
                        {"name":"cta_texto","label":"Texto botón CTA","type":"text","required":false,"placeholder":"Escribir ahora"},
                        {"name":"cta_url","label":"URL botón CTA","type":"text","required":false,"placeholder":"https://wa.me/573000000000"}
                    ]'::jsonb,
                    'tarjeta-contacto-default',
                    'Tarjeta de Contacto — Predeterminada',
                    'Plantilla global por defecto para Tarjeta de Contacto / CTA.',
                    $tpl_contact$<aside class="bg-white border border-slate-200 rounded-2xl p-6 shadow-xs">
  <h3 class="text-lg font-bold text-slate-900">{{titulo}}</h3>
  {{#if subtitulo}}
  <p class="mt-1 text-sm text-slate-600">{{subtitulo}}</p>
  {{/if}}
  <dl class="mt-4 space-y-2.5 text-sm text-slate-700">
    {{#if telefono}}
    <div class="flex items-start gap-2"><dt class="font-semibold text-slate-500 min-w-[70px]">Teléfono:</dt><dd>{{telefono}}</dd></div>
    {{/if}}
    {{#if correo}}
    <div class="flex items-start gap-2"><dt class="font-semibold text-slate-500 min-w-[70px]">Email:</dt><dd>{{correo}}</dd></div>
    {{/if}}
    {{#if horario}}
    <div class="flex items-start gap-2"><dt class="font-semibold text-slate-500 min-w-[70px]">Horario:</dt><dd>{{horario}}</dd></div>
    {{/if}}
    {{#if direccion}}
    <div class="flex items-start gap-2"><dt class="font-semibold text-slate-500 min-w-[70px]">Dirección:</dt><dd>{{direccion}}</dd></div>
    {{/if}}
  </dl>
  {{#if cta_url}}
  <a href="{{cta_url}}" class="mt-5 inline-flex w-full items-center justify-center px-4 py-2.5 rounded-xl bg-brand-600 hover:bg-brand-700 text-white text-sm font-semibold transition-colors">
    {{#if cta_texto}}{{cta_texto}}{{else}}Contactar{{/if}}
  </a>
  {{/if}}
</aside>$tpl_contact$
                )
            ) AS t(s_code, s_name, s_desc, s_fields, t_code, t_name, t_desc, t_body)
        LOOP
            SELECT id INTO v_sid
            FROM content_structures
            WHERE instance_id = inst.id
              AND site_id IS NULL
              AND code = rec.s_code
            LIMIT 1;

            IF v_sid IS NULL THEN
                INSERT INTO content_structures (
                    id, instance_id, site_id, name, code, description, fields, is_active, created_at, updated_at, version
                ) VALUES (
                    gen_random_uuid(),
                    inst.id,
                    NULL,
                    rec.s_name,
                    rec.s_code,
                    rec.s_desc,
                    rec.s_fields,
                    TRUE,
                    NOW(),
                    NOW(),
                    0
                )
                RETURNING id INTO v_sid;
            END IF;

            SELECT id INTO v_tid
            FROM content_templates
            WHERE instance_id = inst.id
              AND code = rec.t_code
            LIMIT 1;

            IF v_tid IS NULL THEN
                INSERT INTO content_templates (
                    id, instance_id, site_id, structure_id, name, code, description, template_body, is_default, is_active, created_at, updated_at, version
                ) VALUES (
                    gen_random_uuid(),
                    inst.id,
                    NULL,
                    v_sid,
                    rec.t_name,
                    rec.t_code,
                    rec.t_desc,
                    rec.t_body,
                    TRUE,
                    TRUE,
                    NOW(),
                    NOW(),
                    0
                );
            END IF;
        END LOOP;
    END LOOP;
END $$;
