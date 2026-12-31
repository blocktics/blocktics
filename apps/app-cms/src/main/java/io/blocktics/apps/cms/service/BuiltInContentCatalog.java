package io.blocktics.apps.cms.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Catálogo de Estructuras y Plantillas globales integradas para contenidos editoriales/comerciales
 * (migrados desde los antiguos widgets estáticos de presentación y conversión).
 */
public final class BuiltInContentCatalog {

    public static final String CODE_HERO_BANNER = "hero-banner";
    public static final String CODE_BANNER_CTA = "banner-cta";
    public static final String CODE_FEATURE_GRID = "bento-beneficios";
    public static final String CODE_SPLIT_SHOWCASE = "seccion-destacada";
    public static final String CODE_PRICING_TIERS = "planes-comparativa";
    public static final String CODE_FAQ_ACCORDION = "preguntas-frecuentes";
    public static final String CODE_CONTACT_CTA = "tarjeta-contacto";

    public record BuiltInStructureSpec(
            String code,
            String name,
            String description,
            List<Map<String, Object>> fields,
            String templateCode,
            String templateName,
            String templateDescription,
            String templateBody
    ) {}

    private BuiltInContentCatalog() {}

    public static List<BuiltInStructureSpec> editorialStructures() {
        return List.of(
                heroBanner(),
                bannerCta(),
                featureGrid(),
                splitShowcase(),
                pricingTiers(),
                faqAccordion(),
                contactCta()
        );
    }

    private static BuiltInStructureSpec heroBanner() {
        List<Map<String, Object>> fields = List.of(
                field("etiqueta", "Etiqueta superior (badge)", "text", false, "Plataforma Modular"),
                field("titulo", "Título principal", "text", true, "Lanza portales y apps de negocio en semanas"),
                field("subtitulo", "Subtítulo", "textarea", false, "Descripción breve de tu propuesta de valor"),
                field("imagen_fondo", "Imagen de fondo (opcional)", "image", false, "/cms/demo-site/hero-demo.png"),
                field("cta_principal_texto", "Botón principal — Texto", "text", false, "Solicitar Demo"),
                field("cta_principal_url", "Botón principal — URL", "text", false, "/public/sitio/contacto"),
                field("cta_secundario_texto", "Botón secundario — Texto", "text", false, "Explorar más"),
                field("cta_secundario_url", "Botón secundario — URL", "text", false, "/public/sitio/servicios")
        );

        String template = """
                <section class="relative overflow-hidden rounded-3xl bt-band px-6 sm:px-10 lg:px-12 py-24 sm:py-32 shadow-2xl ring-1 ring-white/10">
                  {{#if imagen_fondo}}
                  <img src="{{imagen_fondo}}" alt="" class="absolute inset-0 w-full h-full object-cover opacity-40 scale-105" aria-hidden="true"/>
                  <div class="absolute inset-0 bt-band-overlay" aria-hidden="true"></div>
                  {{/if}}
                  <div class="pointer-events-none absolute -top-24 -right-24 w-96 h-96 rounded-full bg-brand-500/25 blur-3xl" aria-hidden="true"></div>
                  <div class="pointer-events-none absolute -bottom-24 left-1/3 w-80 h-80 rounded-full bt-band-glow blur-3xl" aria-hidden="true"></div>
                  <div class="relative z-10 max-w-7xl mx-auto">
                    <div class="max-w-3xl">
                    {{#if etiqueta}}
                    <span class="inline-flex items-center gap-2 px-4 py-1.5 rounded-full text-xs font-semibold bg-white/10 bt-band-soft border border-white/15 backdrop-blur-md mb-6 shadow-sm">
                      <span class="w-2 h-2 rounded-full bg-brand-400 animate-pulse"></span>
                      {{etiqueta}}
                    </span>
                    {{/if}}
                    <h1 class="text-4xl sm:text-5xl lg:text-6xl font-extrabold tracking-tight leading-[1.06] text-white">{{titulo}}</h1>
                    {{#if subtitulo}}
                    <p class="mt-6 text-base sm:text-xl text-slate-200/90 leading-relaxed max-w-2xl">{{subtitulo}}</p>
                    {{/if}}
                    <div class="mt-10 flex flex-wrap items-center gap-4">
                      {{#if cta_principal_url}}
                      <a href="{{cta_principal_url}}" class="inline-flex items-center gap-2 px-7 py-3.5 rounded-xl bg-brand-600 hover:bg-brand-500 text-white font-semibold text-sm shadow-xl shadow-brand-600/30 hover:-translate-y-0.5 transition-all">
                        <span>{{#if cta_principal_texto}}{{cta_principal_texto}}{{else}}Conocer más{{/if}}</span>
                        <span aria-hidden="true">→</span>
                      </a>
                      {{/if}}
                      {{#if cta_secundario_url}}
                      <a href="{{cta_secundario_url}}" class="inline-flex items-center px-7 py-3.5 rounded-xl bg-white/10 hover:bg-white/20 text-white font-semibold text-sm border border-white/20 backdrop-blur-md transition-all">
                        {{#if cta_secundario_texto}}{{cta_secundario_texto}}{{else}}Ver más{{/if}}
                      </a>
                      {{/if}}
                    </div>
                    </div>
                  </div>
                </section>""";

        return new BuiltInStructureSpec(
                CODE_HERO_BANNER,
                "Hero / Banner Principal",
                "Banner destacado con imagen de fondo opcional, badge, título, subtítulo y hasta dos botones CTA.",
                fields,
                "hero-banner-default",
                "Hero / Banner — Predeterminada",
                "Plantilla global por defecto para Hero / Banner Principal.",
                template
        );
    }

    private static BuiltInStructureSpec bannerCta() {
        List<Map<String, Object>> fields = List.of(
                field("etiqueta", "Etiqueta superior (badge)", "text", false, "Arquitectura moderna"),
                field("titulo", "Título principal", "text", true, "Lanza más rápido sin comprometer control ni seguridad"),
                field("subtitulo", "Subtítulo", "textarea", false, "Combina secciones lado a lado, degradados y componentes dinámicos."),
                field("imagen_fondo", "Imagen de fondo (opcional)", "image", false, ""),
                field("estadistica_1", "Indicador 1 (opcional)", "text", false, "< 5 min"),
                field("estadistica_1_label", "Etiqueta Indicador 1", "text", false, "Despliegue Docker"),
                field("estadistica_2", "Indicador 2 (opcional)", "text", false, "0 JARs"),
                field("estadistica_2_label", "Etiqueta Indicador 2", "text", false, "Para cambiar diseño"),
                field("estadistica_3", "Indicador 3 (opcional)", "text", false, "100%"),
                field("estadistica_3_label", "Etiqueta Indicador 3", "text", false, "Aislamiento multi-tenant"),
                field("cta_principal_texto", "Botón principal — Texto", "text", false, "Solicitar Demo"),
                field("cta_principal_url", "Botón principal — URL", "text", false, "/public/sitio/contacto"),
                field("cta_secundario_texto", "Botón secundario — Texto", "text", false, "Ver Plataforma"),
                field("cta_secundario_url", "Botón secundario — URL", "text", false, "/public/sitio/plataforma")
        );

        String template = """
                <section class="relative overflow-hidden rounded-3xl bt-band px-6 sm:px-10 lg:px-12 py-16 sm:py-24 shadow-2xl">
                  {{#if imagen_fondo}}
                  <img src="{{imagen_fondo}}" alt="" class="absolute inset-0 w-full h-full object-cover opacity-30" aria-hidden="true"/>
                  <div class="absolute inset-0 bt-band-overlay" aria-hidden="true"></div>
                  {{/if}}
                  <div class="pointer-events-none absolute -top-20 right-10 w-80 h-80 rounded-full bg-brand-500/30 blur-3xl" aria-hidden="true"></div>
                  <div class="pointer-events-none absolute -bottom-24 left-10 w-72 h-72 rounded-full bt-band-glow blur-3xl" aria-hidden="true"></div>
                  <div class="relative z-10 max-w-7xl mx-auto flex flex-col lg:flex-row lg:items-center lg:justify-between gap-10">
                    <div class="max-w-2xl space-y-5">
                      {{#if etiqueta}}
                      <span class="inline-flex items-center gap-2 px-3.5 py-1 rounded-full text-xs font-bold uppercase tracking-wider bg-white/10 bt-band-soft border border-white/15 backdrop-blur-md">
                        <span class="w-1.5 h-1.5 rounded-full bg-brand-400"></span>
                        {{etiqueta}}
                      </span>
                      {{/if}}
                      <h2 class="text-3xl sm:text-4xl lg:text-5xl font-extrabold tracking-tight leading-tight text-white">{{titulo}}</h2>
                      {{#if subtitulo}}
                      <p class="text-base sm:text-lg text-slate-200/90 leading-relaxed">{{subtitulo}}</p>
                      {{/if}}
                      <div class="pt-2 flex flex-wrap items-center gap-3.5">
                        {{#if cta_principal_url}}
                        <a href="{{cta_principal_url}}" class="inline-flex items-center gap-2 px-6 py-3 rounded-xl bg-white bt-band-cta hover:bg-slate-100 font-bold text-sm shadow-lg hover:-translate-y-0.5 transition-all">
                          <span>{{#if cta_principal_texto}}{{cta_principal_texto}}{{else}}Comenzar{{/if}}</span>
                          <span aria-hidden="true">→</span>
                        </a>
                        {{/if}}
                        {{#if cta_secundario_url}}
                        <a href="{{cta_secundario_url}}" class="inline-flex items-center px-6 py-3 rounded-xl bg-white/10 hover:bg-white/20 text-white font-semibold text-sm border border-white/20 backdrop-blur-md transition-all">
                          {{#if cta_secundario_texto}}{{cta_secundario_texto}}{{else}}Saber más{{/if}}
                        </a>
                        {{/if}}
                      </div>
                    </div>
                    {{#if estadistica_1}}
                    <div class="grid grid-cols-1 sm:grid-cols-3 lg:grid-cols-1 gap-3.5 lg:min-w-[270px]">
                      <div class="rounded-2xl bg-white/10 border border-white/15 backdrop-blur-md px-5 py-4">
                        <p class="text-2xl sm:text-3xl font-extrabold text-white tracking-tight">{{estadistica_1}}</p>
                        {{#if estadistica_1_label}}<p class="text-xs bt-band-soft-muted mt-0.5">{{estadistica_1_label}}</p>{{/if}}
                      </div>
                      {{#if estadistica_2}}
                      <div class="rounded-2xl bg-white/10 border border-white/15 backdrop-blur-md px-5 py-4">
                        <p class="text-2xl sm:text-3xl font-extrabold text-white tracking-tight">{{estadistica_2}}</p>
                        {{#if estadistica_2_label}}<p class="text-xs bt-band-soft-muted mt-0.5">{{estadistica_2_label}}</p>{{/if}}
                      </div>
                      {{/if}}
                      {{#if estadistica_3}}
                      <div class="rounded-2xl bg-white/10 border border-white/15 backdrop-blur-md px-5 py-4">
                        <p class="text-2xl sm:text-3xl font-extrabold text-white tracking-tight">{{estadistica_3}}</p>
                        {{#if estadistica_3_label}}<p class="text-xs bt-band-soft-muted mt-0.5">{{estadistica_3_label}}</p>{{/if}}
                      </div>
                      {{/if}}
                    </div>
                    {{/if}}
                  </div>
                </section>""";

        return new BuiltInStructureSpec(
                CODE_BANNER_CTA,
                "Banner Lado a Lado / Banda Destacada",
                "Banner moderno de ancho completo con fondo degradado o imagen, indicadores KPI opcionales y botones CTA.",
                fields,
                "banner-cta-default",
                "Banner Lado a Lado — Predeterminada",
                "Plantilla global por defecto para Banner Lado a Lado / Banda Destacada.",
                template
        );
    }

    private static BuiltInStructureSpec featureGrid() {
        List<Map<String, Object>> fields = List.of(
                field("etiqueta", "Etiqueta superior", "text", false, "Ventaja competitiva"),
                field("titulo", "Título de sección", "text", true, "Diseñado para resultados reales"),
                field("subtitulo", "Subtítulo (opcional)", "textarea", false, ""),
                repeatable("beneficios", "Tarjetas de beneficios / métricas", true, List.of(
                        field("metrica", "Métrica / Indicador", "text", false, "99%"),
                        field("titulo", "Título", "text", true, "Atención experta"),
                        field("descripcion", "Descripción", "textarea", false, "Acompañamiento personalizado en cada paso.")
                ))
        );

        String template = """
                <section class="space-y-6">
                  <div class="max-w-2xl">
                    {{#if etiqueta}}
                    <span class="inline-flex items-center px-3 py-1 rounded-full text-xs font-bold uppercase tracking-wider bg-brand-50 text-brand-700 mb-3">{{etiqueta}}</span>
                    {{/if}}
                    {{#if titulo}}
                    <h2 class="text-2xl sm:text-3xl font-extrabold bt-heading tracking-tight">{{titulo}}</h2>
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
                      <h3 class="text-base font-bold bt-heading">{{titulo}}</h3>
                      {{#if descripcion}}
                      <p class="mt-2 text-sm text-slate-600 leading-relaxed">{{descripcion}}</p>
                      {{/if}}
                    </div>
                    {{/each}}
                  </div>
                </section>""";

        return new BuiltInStructureSpec(
                CODE_FEATURE_GRID,
                "Bento de Beneficios y Métricas",
                "Grilla adaptable de tarjetas con indicadores destacados, títulos y propuesta de valor.",
                fields,
                "bento-beneficios-default",
                "Bento de Beneficios — Predeterminada",
                "Plantilla global por defecto para Bento de Beneficios y Métricas.",
                template
        );
    }

    private static BuiltInStructureSpec splitShowcase() {
        List<Map<String, Object>> fields = List.of(
                field("etiqueta", "Etiqueta superior", "text", false, "Arquitectura Core + SDK"),
                field("titulo", "Título", "text", true, "Construye tu vertical sin duplicar el núcleo"),
                field("descripcion", "Descripción", "textarea", false, "Explica la propuesta de valor en 2 o 3 líneas."),
                field("imagen_url", "Imagen destacada", "image", false, "/cms/demo-site/feature-architecture.png"),
                field("imagen_alt", "Texto alternativo de imagen", "text", false, "Vista destacada"),
                field("imagen_a_la_derecha", "Mostrar imagen a la derecha", "boolean", false, ""),
                repeatable("puntos", "Lista de beneficios / puntos clave", false, List.of(
                        field("texto", "Punto clave", "text", true, "Aislamiento multi-tenant nativo")
                )),
                field("cta_texto", "Texto botón CTA (opcional)", "text", false, "Explorar más"),
                field("cta_url", "URL botón CTA (opcional)", "text", false, "/public/sitio/plataforma")
        );

        String template = """
                <section class="group">
                  <div class="grid grid-cols-1 lg:grid-cols-12 gap-10 lg:gap-14 items-center">
                    <div class="lg:col-span-6 {{#if imagen_a_la_derecha}}lg:order-2{{/if}}">
                      <div class="relative overflow-hidden rounded-3xl bg-slate-900 aspect-[16/10] shadow-2xl ring-1 ring-slate-900/10">
                        {{#if imagen_url}}
                        <img src="{{imagen_url}}" alt="{{imagen_alt}}" class="w-full h-full object-cover group-hover:scale-[1.03] transition-transform duration-700 ease-out" loading="lazy"/>
                        {{else}}
                        <div class="w-full h-full bg-gradient-to-br from-brand-600 to-slate-900 flex items-center justify-center text-white/80 text-sm font-semibold">Imagen destacada</div>
                        {{/if}}
                      </div>
                    </div>
                    <div class="lg:col-span-6 {{#if imagen_a_la_derecha}}lg:order-1{{/if}} space-y-5">
                      {{#if etiqueta}}
                      <span class="inline-flex items-center gap-2 px-3.5 py-1 rounded-full text-xs font-bold uppercase tracking-wider bg-brand-50 text-brand-700">
                        <span class="w-1.5 h-1.5 rounded-full bg-brand-600"></span>
                        {{etiqueta}}
                      </span>
                      {{/if}}
                      {{#if titulo}}
                      <h2 class="text-3xl sm:text-4xl font-extrabold bt-heading tracking-tight leading-tight">{{titulo}}</h2>
                      {{/if}}
                      {{#if descripcion}}
                      <p class="text-base text-slate-600 leading-relaxed">{{descripcion}}</p>
                      {{/if}}
                      <ul class="space-y-3 pt-1">
                        {{#each puntos}}
                        <li class="flex items-start gap-3 text-sm sm:text-base text-slate-700">
                          <span class="mt-0.5 inline-flex items-center justify-center w-5 h-5 rounded-full bg-brand-600 text-white shrink-0 text-xs font-bold shadow-xs">✓</span>
                          <span>{{texto}}</span>
                        </li>
                        {{/each}}
                      </ul>
                      {{#if cta_url}}
                      <div class="pt-3">
                        <a href="{{cta_url}}" class="inline-flex items-center gap-2 px-6 py-3 rounded-xl bg-brand-600 hover:bg-brand-700 text-white text-sm font-semibold shadow-md shadow-brand-600/20 hover:-translate-y-0.5 transition-all">
                          <span>{{#if cta_texto}}{{cta_texto}}{{else}}Ver más{{/if}}</span>
                          <span aria-hidden="true">→</span>
                        </a>
                      </div>
                      {{/if}}
                    </div>
                  </div>
                </section>""";

        return new BuiltInStructureSpec(
                CODE_SPLIT_SHOWCASE,
                "Sección Destacada 50/50",
                "Bloque editorial con imagen a izquierda o derecha, lista de puntos clave y botón CTA.",
                fields,
                "seccion-destacada-default",
                "Sección Destacada 50/50 — Predeterminada",
                "Plantilla global por defecto para Sección Destacada 50/50.",
                template
        );
    }

    private static BuiltInStructureSpec pricingTiers() {
        List<Map<String, Object>> fields = List.of(
                field("etiqueta", "Etiqueta superior", "text", false, "Modelos de implementación"),
                field("titulo", "Título", "text", true, "Elige cómo despegar tu plataforma"),
                field("subtitulo", "Subtítulo", "textarea", false, "Escala a tu ritmo con planes claros."),
                repeatable("planes", "Planes / Niveles", true, List.of(
                        field("nombre", "Nombre del plan", "text", true, "Starter"),
                        field("etiqueta", "Badge (ej. Recomendado)", "text", false, "Rápido"),
                        field("precio", "Precio o tiempo", "text", true, "1 – 2 semanas"),
                        field("descripcion", "Descripción breve", "textarea", false, "Ideal para portales institucionales."),
                        field("destacado", "Resaltar como plan recomendado", "boolean", false, ""),
                        field("caracteristica_1", "Característica 1", "text", false, ""),
                        field("caracteristica_2", "Característica 2", "text", false, ""),
                        field("caracteristica_3", "Característica 3", "text", false, ""),
                        field("caracteristica_4", "Característica 4 (opcional)", "text", false, ""),
                        field("cta_texto", "Texto del botón", "text", false, "Solicitar plan"),
                        field("cta_url", "URL del botón", "text", false, "/public/sitio/contacto")
                ))
        );

        String template = """
                <section class="space-y-8">
                  <div class="text-center max-w-2xl mx-auto">
                    {{#if etiqueta}}
                    <span class="inline-flex items-center px-3 py-1 rounded-full text-xs font-bold uppercase tracking-wider bg-brand-50 text-brand-700 mb-3">{{etiqueta}}</span>
                    {{/if}}
                    {{#if titulo}}
                    <h2 class="text-2xl sm:text-4xl font-extrabold bt-heading tracking-tight">{{titulo}}</h2>
                    {{/if}}
                    {{#if subtitulo}}
                    <p class="mt-3 text-sm sm:text-base text-slate-600">{{subtitulo}}</p>
                    {{/if}}
                  </div>
                  <div class="grid grid-cols-1 lg:grid-cols-3 gap-6 items-stretch">
                    {{#each planes}}
                    {{#if destacado}}
                    <div class="relative bt-plan-featured rounded-3xl p-7 shadow-xl ring-2 hover:-translate-y-1 transition-all duration-300 flex flex-col justify-between">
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
                          <h3 class="text-lg font-extrabold bt-heading">{{nombre}}</h3>
                          {{#if etiqueta}}<span class="px-2.5 py-0.5 rounded-full text-[11px] font-bold bg-slate-100 text-slate-700">{{etiqueta}}</span>{{/if}}
                        </div>
                        <p class="mt-4 text-2xl font-extrabold bt-heading tracking-tight">{{precio}}</p>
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
                </section>""";

        return new BuiltInStructureSpec(
                CODE_PRICING_TIERS,
                "Planes y Comparativa",
                "Comparativa de planes o modelos de implementación con soporte para resaltar la opción recomendada.",
                fields,
                "planes-comparativa-default",
                "Planes y Comparativa — Predeterminada",
                "Plantilla global por defecto para Planes y Comparativa.",
                template
        );
    }

    private static BuiltInStructureSpec faqAccordion() {
        List<Map<String, Object>> fields = List.of(
                field("etiqueta", "Etiqueta superior", "text", false, "Preguntas frecuentes"),
                field("titulo", "Título", "text", true, "Resolvemos tus dudas"),
                field("subtitulo", "Subtítulo (opcional)", "textarea", false, ""),
                repeatable("preguntas", "Preguntas y respuestas", true, List.of(
                        field("pregunta", "Pregunta", "text", true, "¿Cómo funciona?"),
                        field("respuesta", "Respuesta", "textarea", true, "Explicación clara y directa.")
                ))
        );

        String template = """
                <section class="grid grid-cols-1 lg:grid-cols-12 gap-8 lg:gap-12 items-start">
                  <div class="lg:col-span-4 space-y-3">
                    {{#if etiqueta}}
                    <span class="inline-flex items-center px-3 py-1 rounded-full text-xs font-bold uppercase tracking-wider bg-brand-50 text-brand-700">{{etiqueta}}</span>
                    {{/if}}
                    {{#if titulo}}
                    <h2 class="text-2xl sm:text-3xl font-extrabold bt-heading tracking-tight leading-tight">{{titulo}}</h2>
                    {{/if}}
                    {{#if subtitulo}}
                    <p class="text-sm sm:text-base text-slate-600 leading-relaxed">{{subtitulo}}</p>
                    {{/if}}
                  </div>
                  <div class="lg:col-span-8 space-y-3">
                    {{#each preguntas}}
                    <details class="group bg-white border border-slate-200/80 rounded-2xl px-6 py-4 shadow-xs hover:border-brand-300 transition-colors">
                      <summary class="w-full flex items-center justify-between gap-4 text-left cursor-pointer list-none">
                        <span class="text-base font-bold bt-heading group-hover:text-brand-600 transition-colors">{{pregunta}}</span>
                        <span class="inline-flex items-center justify-center w-7 h-7 rounded-full bg-slate-100 text-slate-500 group-open:rotate-180 group-open:bg-brand-50 group-open:text-brand-600 transition-all duration-200 shrink-0 font-bold" aria-hidden="true">▾</span>
                      </summary>
                      <div class="mt-3 pt-3 border-t border-slate-100 text-sm text-slate-600 leading-relaxed pr-4">{{respuesta}}</div>
                    </details>
                    {{/each}}
                  </div>
                </section>""";

        return new BuiltInStructureSpec(
                CODE_FAQ_ACCORDION,
                "Preguntas Frecuentes (FAQ)",
                "Acordeón accesible con HTML nativo (<details>/<summary>) para preguntas y respuestas ilimitadas.",
                fields,
                "preguntas-frecuentes-default",
                "Preguntas Frecuentes — Predeterminada",
                "Plantilla global por defecto para Preguntas Frecuentes (FAQ).",
                template
        );
    }

    private static BuiltInStructureSpec contactCta() {
        List<Map<String, Object>> fields = List.of(
                field("titulo", "Título", "text", true, "Contáctanos"),
                field("subtitulo", "Subtítulo", "textarea", false, "Estamos listos para atenderte."),
                field("telefono", "Teléfono / WhatsApp", "phone", false, "+57 300 000 0000"),
                field("correo", "Correo electrónico", "email", false, "contacto@ejemplo.com"),
                field("horario", "Horario de atención", "text", false, "Lun – Vie: 8:00 a.m. – 6:00 p.m."),
                field("direccion", "Dirección", "text", false, "Consultorio 302"),
                field("cta_texto", "Texto botón CTA", "text", false, "Escribir ahora"),
                field("cta_url", "URL botón CTA", "text", false, "https://wa.me/573000000000")
        );

        String template = """
                <aside class="bg-white border border-slate-200 rounded-2xl p-6 shadow-xs">
                  <h3 class="text-lg font-bold bt-heading">{{titulo}}</h3>
                  {{#if subtitulo}}
                  <p class="mt-1 text-sm text-slate-600">{{subtitulo}}</p>
                  {{/if}}
                  <dl class="mt-4 space-y-2.5 text-sm text-slate-700">
                    {{#if telefono}}
                    <div class="flex items-start gap-2"><dt class="font-semibold text-slate-500 min-w-[70px]">{{labels.phone}}</dt><dd>{{telefono}}</dd></div>
                    {{/if}}
                    {{#if correo}}
                    <div class="flex items-start gap-2"><dt class="font-semibold text-slate-500 min-w-[70px]">{{labels.email}}</dt><dd>{{correo}}</dd></div>
                    {{/if}}
                    {{#if horario}}
                    <div class="flex items-start gap-2"><dt class="font-semibold text-slate-500 min-w-[70px]">{{labels.hours}}</dt><dd>{{horario}}</dd></div>
                    {{/if}}
                    {{#if direccion}}
                    <div class="flex items-start gap-2"><dt class="font-semibold text-slate-500 min-w-[70px]">{{labels.address}}</dt><dd>{{direccion}}</dd></div>
                    {{/if}}
                  </dl>
                  {{#if cta_url}}
                  <a href="{{cta_url}}" class="mt-5 inline-flex w-full items-center justify-center px-4 py-2.5 rounded-xl bg-brand-600 hover:bg-brand-700 text-white text-sm font-semibold transition-colors">
                    {{#if cta_texto}}{{cta_texto}}{{else}}Contactar{{/if}}
                  </a>
                  {{/if}}
                </aside>""";

        return new BuiltInStructureSpec(
                CODE_CONTACT_CTA,
                "Tarjeta de Contacto / CTA",
                "Bloque reutilizable con horarios, teléfono, correo, dirección y botón CTA.",
                fields,
                "tarjeta-contacto-default",
                "Tarjeta de Contacto — Predeterminada",
                "Plantilla global por defecto para Tarjeta de Contacto / CTA.",
                template
        );
    }

    private static Map<String, Object> field(String name, String label, String type, boolean required, String placeholder) {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("name", name);
        f.put("label", label);
        f.put("type", type);
        f.put("required", required);
        if (placeholder != null && !placeholder.isEmpty()) {
            f.put("placeholder", placeholder);
        }
        return f;
    }

    private static Map<String, Object> repeatable(String name, String label, boolean required, List<Map<String, Object>> subFields) {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("name", name);
        f.put("label", label);
        f.put("type", "repeatable");
        f.put("required", required);
        f.put("fields", subFields);
        return f;
    }
}
