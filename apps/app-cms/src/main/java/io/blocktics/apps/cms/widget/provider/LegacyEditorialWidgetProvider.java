package io.blocktics.apps.cms.widget.provider;

import io.blocktics.platform.widget.PageWidgetDefinition;
import io.blocktics.platform.widget.PageWidgetDefinition.ConfigField;
import io.blocktics.platform.widget.PageWidgetProvider;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Proveedor legacy con los 6 bloques editoriales migrados a Contenidos Web (Estructura + Plantilla).
 * Marcado como {@link #isLegacy()} = true: no aparece en el selector de nuevos widgets del Page Builder,
 * se conserva únicamente para retrocompatibilidad de páginas existentes en base de datos (ADR-0055).
 */
@Component
public class LegacyEditorialWidgetProvider implements PageWidgetProvider {

    @Override
    public int order() {
        return 900;
    }

    @Override
    public boolean isLegacy() {
        return true;
    }

    @Override
    public List<PageWidgetDefinition> definitions() {
        return List.of(
                heroBanner(),
                featureGrid(),
                splitShowcase(),
                pricingTiers(),
                faqAccordion(),
                contactCta()
        );
    }

    @Override
    public void enrichConfig(String widgetCode, Map<String, Object> mergedConfig) {
        if ("split-showcase".equals(widgetCode)) {
            Object imagePos = mergedConfig.get("imagePosition");
            mergedConfig.put("isImageRight", imagePos != null && "right".equalsIgnoreCase(imagePos.toString()));
        }
    }

    private PageWidgetDefinition heroBanner() {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("badge", "");
        defaults.put("title", "");
        defaults.put("subtitle", "");
        defaults.put("imageUrl", "");
        defaults.put("ctaLabel", "Conocer más");
        defaults.put("ctaUrl", "");
        defaults.put("secondaryLabel", "");
        defaults.put("secondaryUrl", "");

        String template = """
                <section class="relative overflow-hidden rounded-3xl bg-gradient-to-br from-slate-950 via-slate-900 to-slate-950 text-white px-7 sm:px-12 py-16 sm:py-24 shadow-xl ring-1 ring-white/10">
                  {{#if config.imageUrl}}
                  <img src="{{config.imageUrl}}" alt="" class="absolute inset-0 w-full h-full object-cover opacity-50 scale-105" aria-hidden="true"/>
                  <div class="absolute inset-0 bg-gradient-to-r from-slate-950/92 via-slate-950/75 to-slate-900/35" aria-hidden="true"></div>
                  {{/if}}
                  <div class="relative z-10 max-w-3xl">
                    {{#if config.badge}}
                    <span class="inline-flex items-center gap-2 px-3.5 py-1.5 rounded-full text-xs font-semibold bg-white/10 text-white border border-white/15 backdrop-blur-md mb-6">
                      <span class="w-2 h-2 rounded-full bg-brand-400"></span>
                      {{config.badge}}
                    </span>
                    {{/if}}
                    <h1 class="text-3xl sm:text-5xl lg:text-6xl font-extrabold tracking-tight leading-[1.08]">
                      {{#if config.title}}{{config.title}}{{else}}{{page.title}}{{/if}}
                    </h1>
                    {{#if config.subtitle}}
                    <p class="mt-5 text-base sm:text-lg text-slate-200/90 leading-relaxed max-w-2xl">{{config.subtitle}}</p>
                    {{else}}
                      {{#if page.description}}
                      <p class="mt-5 text-base sm:text-lg text-slate-200/90 leading-relaxed max-w-2xl">{{page.description}}</p>
                      {{/if}}
                    {{/if}}
                    <div class="mt-9 flex flex-wrap items-center gap-3.5">
                      {{#if config.ctaUrl}}
                      <a href="{{config.ctaUrl}}" class="inline-flex items-center gap-2 px-6 py-3.5 rounded-xl bg-brand-600 hover:bg-brand-700 text-white font-semibold text-sm shadow-lg shadow-brand-600/25 hover:-translate-y-0.5 transition-all">
                        <span>{{config.ctaLabel}}</span>
                        <span aria-hidden="true">→</span>
                      </a>
                      {{/if}}
                      {{#if config.secondaryUrl}}
                      <a href="{{config.secondaryUrl}}" class="inline-flex items-center px-6 py-3.5 rounded-xl bg-white/10 hover:bg-white/20 text-white font-semibold text-sm border border-white/20 backdrop-blur-md transition-all">
                        {{config.secondaryLabel}}
                      </a>
                      {{/if}}
                    </div>
                  </div>
                </section>
                """;

        return new PageWidgetDefinition(
                "hero-banner",
                "Hero / Banner Principal",
                "Presentación",
                "Banner destacado (legacy — usar Estructura + Plantilla Hero / Banner Principal).",
                "sparkles",
                List.of("hero", "main"),
                defaults,
                List.of(
                        ConfigField.text("badge", "Etiqueta superior (badge)", "Atención especializada"),
                        ConfigField.text("title", "Título (vacío = título de página)", "Tu sonrisa en las mejores manos"),
                        ConfigField.textarea("subtitle", "Subtítulo", "Descripción breve de tu propuesta de valor"),
                        ConfigField.text("imageUrl", "URL imagen de fondo (opcional)", "/cms/demo-site/hero-demo.png"),
                        ConfigField.text("ctaLabel", "Botón principal", "Agendar cita"),
                        ConfigField.text("ctaUrl", "URL botón principal", "/public/sitio/contacto"),
                        ConfigField.text("secondaryLabel", "Botón secundario (opcional)", "Ver servicios"),
                        ConfigField.text("secondaryUrl", "URL botón secundario (opcional)", "/public/sitio/servicios")
                ),
                List.of("site.name", "page.title", "page.description", "config.badge", "config.title", "config.subtitle", "config.imageUrl", "config.ctaLabel", "config.ctaUrl", "config.secondaryLabel", "config.secondaryUrl"),
                template
        );
    }

    private PageWidgetDefinition featureGrid() {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("eyebrow", "Por qué elegirnos");
        defaults.put("title", "Diseñado para resultados reales");
        defaults.put("item1Title", "Atención experta");
        defaults.put("item1Desc", "Procesos claros y acompañamiento personalizado en cada paso.");
        defaults.put("item1Stat", "99%");
        defaults.put("item2Title", "Tecnología moderna");
        defaults.put("item2Desc", "Experiencia rápida, segura y accesible desde cualquier dispositivo.");
        defaults.put("item2Stat", "24/7");
        defaults.put("item3Title", "Confianza comprobada");
        defaults.put("item3Desc", "Estándares de calidad y transparencia en cada servicio.");
        defaults.put("item3Stat", "+500");

        String template = """
                <section class="space-y-6">
                  <div class="max-w-2xl">
                    {{#if config.eyebrow}}
                    <span class="inline-flex items-center px-3 py-1 rounded-full text-xs font-bold uppercase tracking-wider bg-brand-50 text-brand-700 mb-3">{{config.eyebrow}}</span>
                    {{/if}}
                    {{#if config.title}}
                    <h2 class="text-2xl sm:text-3xl font-extrabold text-slate-900 tracking-tight">{{config.title}}</h2>
                    {{/if}}
                  </div>
                  <div class="grid grid-cols-1 md:grid-cols-3 gap-5">
                    <div class="group relative overflow-hidden bg-white border border-slate-200/80 rounded-2xl p-6 shadow-xs">
                      {{#if config.item1Stat}}<p class="text-3xl font-extrabold text-brand-600 tracking-tight mb-2">{{config.item1Stat}}</p>{{/if}}
                      <h3 class="text-base font-bold text-slate-900">{{config.item1Title}}</h3>
                      <p class="mt-2 text-sm text-slate-600 leading-relaxed">{{config.item1Desc}}</p>
                    </div>
                    <div class="group relative overflow-hidden bg-white border border-slate-200/80 rounded-2xl p-6 shadow-xs">
                      {{#if config.item2Stat}}<p class="text-3xl font-extrabold text-brand-600 tracking-tight mb-2">{{config.item2Stat}}</p>{{/if}}
                      <h3 class="text-base font-bold text-slate-900">{{config.item2Title}}</h3>
                      <p class="mt-2 text-sm text-slate-600 leading-relaxed">{{config.item2Desc}}</p>
                    </div>
                    <div class="group relative overflow-hidden bg-white border border-slate-200/80 rounded-2xl p-6 shadow-xs">
                      {{#if config.item3Stat}}<p class="text-3xl font-extrabold text-brand-600 tracking-tight mb-2">{{config.item3Stat}}</p>{{/if}}
                      <h3 class="text-base font-bold text-slate-900">{{config.item3Title}}</h3>
                      <p class="mt-2 text-sm text-slate-600 leading-relaxed">{{config.item3Desc}}</p>
                    </div>
                  </div>
                </section>
                """;

        return new PageWidgetDefinition(
                "feature-grid",
                "Bento de Beneficios y Métricas",
                "Presentación",
                "Grilla de 3 tarjetas (legacy — usar Estructura + Plantilla Bento de Beneficios).",
                "squares-plus",
                List.of("hero", "main"),
                defaults,
                List.of(
                        ConfigField.text("eyebrow", "Etiqueta superior", "Por qué elegirnos"),
                        ConfigField.text("title", "Título de sección", "Nuestra propuesta de valor"),
                        ConfigField.text("item1Stat", "Métrica 1", "99%"),
                        ConfigField.text("item1Title", "Título tarjeta 1", "Atención experta"),
                        ConfigField.text("item1Desc", "Descripción 1", "Acompañamiento personalizado"),
                        ConfigField.text("item2Stat", "Métrica 2", "24/7"),
                        ConfigField.text("item2Title", "Título tarjeta 2", "Tecnología moderna"),
                        ConfigField.text("item2Desc", "Descripción 2", "Rápido y seguro"),
                        ConfigField.text("item3Stat", "Métrica 3", "+500"),
                        ConfigField.text("item3Title", "Título tarjeta 3", "Confianza comprobada"),
                        ConfigField.text("item3Desc", "Descripción 3", "Resultados verificables")
                ),
                List.of("config.eyebrow", "config.title", "config.item1Stat", "config.item1Title", "config.item1Desc", "config.item2Stat", "config.item2Title", "config.item2Desc", "config.item3Stat", "config.item3Title", "config.item3Desc"),
                template
        );
    }

    private PageWidgetDefinition splitShowcase() {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("eyebrow", "Plataforma");
        defaults.put("title", "Arquitectura pensada para escalar");
        defaults.put("description", "Separa la plataforma base del código de tu negocio.");
        defaults.put("point1", "Aislamiento multi-tenant nativo");
        defaults.put("point2", "Personalización visual sin temas JAR");
        defaults.put("point3", "Despliegue reproducible con Docker");
        defaults.put("imageUrl", "");
        defaults.put("imageAlt", "Vista destacada");
        defaults.put("imagePosition", "left");
        defaults.put("ctaLabel", "Explorar más");
        defaults.put("ctaUrl", "");

        String template = """
                <section class="bg-white/95 border border-slate-200/80 rounded-3xl p-6 sm:p-10 shadow-sm">
                  <div class="grid grid-cols-1 lg:grid-cols-12 gap-8 lg:gap-12 items-center">
                    <div class="lg:col-span-6 {{#if config.isImageRight}}lg:order-2{{/if}}">
                      <div class="relative overflow-hidden rounded-2xl bg-slate-900 aspect-[16/10]">
                        {{#if config.imageUrl}}
                        <img src="{{config.imageUrl}}" alt="{{config.imageAlt}}" class="w-full h-full object-cover" loading="lazy"/>
                        {{/if}}
                      </div>
                    </div>
                    <div class="lg:col-span-6 {{#if config.isImageRight}}lg:order-1{{/if}} space-y-5">
                      {{#if config.eyebrow}}<span class="inline-flex px-3 py-1 rounded-full text-xs font-bold uppercase bg-brand-50 text-brand-700">{{config.eyebrow}}</span>{{/if}}
                      {{#if config.title}}<h2 class="text-2xl sm:text-3xl font-extrabold text-slate-900">{{config.title}}</h2>{{/if}}
                      {{#if config.description}}<p class="text-sm sm:text-base text-slate-600">{{config.description}}</p>{{/if}}
                      <ul class="space-y-2 text-sm text-slate-700">
                        {{#if config.point1}}<li>✓ {{config.point1}}</li>{{/if}}
                        {{#if config.point2}}<li>✓ {{config.point2}}</li>{{/if}}
                        {{#if config.point3}}<li>✓ {{config.point3}}</li>{{/if}}
                      </ul>
                      {{#if config.ctaUrl}}<a href="{{config.ctaUrl}}" class="inline-flex px-5 py-2.5 rounded-xl bg-brand-600 text-white text-sm font-semibold">{{config.ctaLabel}}</a>{{/if}}
                    </div>
                  </div>
                </section>
                """;

        return new PageWidgetDefinition(
                "split-showcase",
                "Sección Destacada 50/50",
                "Presentación",
                "Bloque 50/50 (legacy — usar Estructura + Plantilla Sección Destacada).",
                "view-columns",
                List.of("hero", "main"),
                defaults,
                List.of(
                        ConfigField.select("imagePosition", "Posición de la imagen", List.of("left", "right")),
                        ConfigField.text("eyebrow", "Etiqueta superior", "Plataforma"),
                        ConfigField.text("title", "Título", "Construye tu vertical"),
                        ConfigField.textarea("description", "Descripción", "Explica tu propuesta de valor."),
                        ConfigField.text("point1", "Beneficio 1", ""),
                        ConfigField.text("point2", "Beneficio 2", ""),
                        ConfigField.text("point3", "Beneficio 3", ""),
                        ConfigField.text("imageUrl", "URL de imagen", ""),
                        ConfigField.text("imageAlt", "Texto alternativo imagen", ""),
                        ConfigField.text("ctaLabel", "Texto botón CTA", "Ver más"),
                        ConfigField.text("ctaUrl", "URL botón CTA", "")
                ),
                List.of("config.isImageRight", "config.eyebrow", "config.title", "config.description", "config.point1", "config.point2", "config.point3", "config.imageUrl", "config.imageAlt", "config.ctaLabel", "config.ctaUrl"),
                template
        );
    }

    private PageWidgetDefinition pricingTiers() {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("eyebrow", "Modelos de implementación");
        defaults.put("title", "Elige cómo despegar tu plataforma");
        defaults.put("subtitle", "");
        defaults.put("plan1Name", "Starter");
        defaults.put("plan1Badge", "Rápido");
        defaults.put("plan1Price", "1 – 2 semanas");
        defaults.put("plan1Desc", "");
        defaults.put("plan1Feature1", "");
        defaults.put("plan1Feature2", "");
        defaults.put("plan1Feature3", "");
        defaults.put("plan1CtaLabel", "Solicitar");
        defaults.put("plan1CtaUrl", "");
        defaults.put("plan2Name", "Business SDK");
        defaults.put("plan2Badge", "Recomendado");
        defaults.put("plan2Price", "3 – 6 semanas");
        defaults.put("plan2Desc", "");
        defaults.put("plan2Feature1", "");
        defaults.put("plan2Feature2", "");
        defaults.put("plan2Feature3", "");
        defaults.put("plan2CtaLabel", "Agendar demo");
        defaults.put("plan2CtaUrl", "");
        defaults.put("plan3Name", "Enterprise");
        defaults.put("plan3Badge", "A medida");
        defaults.put("plan3Price", "Arquitectura dedicada");
        defaults.put("plan3Desc", "");
        defaults.put("plan3Feature1", "");
        defaults.put("plan3Feature2", "");
        defaults.put("plan3Feature3", "");
        defaults.put("plan3CtaLabel", "Contactar");
        defaults.put("plan3CtaUrl", "");

        String template = """
                <section class="space-y-8">
                  <div class="text-center max-w-2xl mx-auto">
                    {{#if config.eyebrow}}<span class="inline-flex px-3 py-1 rounded-full text-xs font-bold uppercase bg-brand-50 text-brand-700 mb-3">{{config.eyebrow}}</span>{{/if}}
                    {{#if config.title}}<h2 class="text-2xl sm:text-4xl font-extrabold text-slate-900">{{config.title}}</h2>{{/if}}
                    {{#if config.subtitle}}<p class="mt-3 text-sm sm:text-base text-slate-600">{{config.subtitle}}</p>{{/if}}
                  </div>
                  <div class="grid grid-cols-1 lg:grid-cols-3 gap-6">
                    <div class="bg-white border border-slate-200 rounded-3xl p-7">
                      <h3 class="text-lg font-extrabold text-slate-900">{{config.plan1Name}}</h3>
                      <p class="mt-4 text-2xl font-extrabold text-slate-900">{{config.plan1Price}}</p>
                      <p class="mt-2 text-sm text-slate-600">{{config.plan1Desc}}</p>
                    </div>
                    <div class="bg-slate-950 text-white rounded-3xl p-7 ring-2 ring-brand-500">
                      <h3 class="text-lg font-extrabold text-white">{{config.plan2Name}}</h3>
                      <p class="mt-4 text-2xl font-extrabold text-white">{{config.plan2Price}}</p>
                      <p class="mt-2 text-sm text-slate-300">{{config.plan2Desc}}</p>
                    </div>
                    <div class="bg-white border border-slate-200 rounded-3xl p-7">
                      <h3 class="text-lg font-extrabold text-slate-900">{{config.plan3Name}}</h3>
                      <p class="mt-4 text-2xl font-extrabold text-slate-900">{{config.plan3Price}}</p>
                      <p class="mt-2 text-sm text-slate-600">{{config.plan3Desc}}</p>
                    </div>
                  </div>
                </section>
                """;

        return new PageWidgetDefinition(
                "pricing-tiers",
                "Planes y Comparativa",
                "Conversión",
                "Comparativa de 3 planes (legacy — usar Estructura + Plantilla Planes y Comparativa).",
                "currency-dollar",
                List.of("hero", "main"),
                defaults,
                List.of(
                        ConfigField.text("eyebrow", "Etiqueta superior", "Planes"),
                        ConfigField.text("title", "Título", "Modelos de implementación"),
                        ConfigField.text("subtitle", "Subtítulo", "Escala a tu ritmo"),
                        ConfigField.text("plan1Name", "Plan 1 — Nombre", "Starter"),
                        ConfigField.text("plan1Price", "Plan 1 — Precio / Tiempo", ""),
                        ConfigField.text("plan2Name", "Plan 2 — Nombre", "Business"),
                        ConfigField.text("plan2Price", "Plan 2 — Precio / Tiempo", ""),
                        ConfigField.text("plan3Name", "Plan 3 — Nombre", "Enterprise"),
                        ConfigField.text("plan3Price", "Plan 3 — Precio / Tiempo", "")
                ),
                List.of("config.eyebrow", "config.title", "config.subtitle", "config.plan1Name", "config.plan2Name", "config.plan3Name"),
                template
        );
    }

    private PageWidgetDefinition faqAccordion() {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("eyebrow", "Preguntas frecuentes");
        defaults.put("title", "Resolvemos tus dudas");
        defaults.put("q1", "");
        defaults.put("a1", "");
        defaults.put("q2", "");
        defaults.put("a2", "");
        defaults.put("q3", "");
        defaults.put("a3", "");
        defaults.put("q4", "");
        defaults.put("a4", "");

        String template = """
                <section x-data="{ open: 1 }" class="bg-white/95 border border-slate-200/80 rounded-3xl p-6 sm:p-10 shadow-xs space-y-6">
                  <div class="max-w-2xl">
                    {{#if config.eyebrow}}<span class="inline-flex px-3 py-1 rounded-full text-xs font-bold uppercase bg-brand-50 text-brand-700 mb-2">{{config.eyebrow}}</span>{{/if}}
                    {{#if config.title}}<h2 class="text-2xl sm:text-3xl font-extrabold text-slate-900">{{config.title}}</h2>{{/if}}
                  </div>
                  <div class="divide-y divide-slate-200/80 border-t border-slate-200/80">
                    {{#if config.q1}}<details class="py-4"><summary class="font-bold text-slate-900 cursor-pointer">{{config.q1}}</summary><p class="mt-2 text-sm text-slate-600">{{config.a1}}</p></details>{{/if}}
                    {{#if config.q2}}<details class="py-4"><summary class="font-bold text-slate-900 cursor-pointer">{{config.q2}}</summary><p class="mt-2 text-sm text-slate-600">{{config.a2}}</p></details>{{/if}}
                    {{#if config.q3}}<details class="py-4"><summary class="font-bold text-slate-900 cursor-pointer">{{config.q3}}</summary><p class="mt-2 text-sm text-slate-600">{{config.a3}}</p></details>{{/if}}
                    {{#if config.q4}}<details class="py-4"><summary class="font-bold text-slate-900 cursor-pointer">{{config.q4}}</summary><p class="mt-2 text-sm text-slate-600">{{config.a4}}</p></details>{{/if}}
                  </div>
                </section>
                """;

        return new PageWidgetDefinition(
                "faq-accordion",
                "Preguntas Frecuentes (FAQ)",
                "Contenido",
                "Acordeón FAQ (legacy — usar Estructura + Plantilla Preguntas Frecuentes).",
                "question-mark-circle",
                List.of("main", "hero"),
                defaults,
                List.of(
                        ConfigField.text("eyebrow", "Etiqueta superior", "Preguntas frecuentes"),
                        ConfigField.text("title", "Título", "Resolvemos tus dudas"),
                        ConfigField.text("q1", "Pregunta 1", ""),
                        ConfigField.textarea("a1", "Respuesta 1", ""),
                        ConfigField.text("q2", "Pregunta 2", ""),
                        ConfigField.textarea("a2", "Respuesta 2", ""),
                        ConfigField.text("q3", "Pregunta 3", ""),
                        ConfigField.textarea("a3", "Respuesta 3", ""),
                        ConfigField.text("q4", "Pregunta 4", ""),
                        ConfigField.textarea("a4", "Respuesta 4", "")
                ),
                List.of("config.eyebrow", "config.title", "config.q1", "config.a1", "config.q2", "config.a2", "config.q3", "config.a3", "config.q4", "config.a4"),
                template
        );
    }

    private PageWidgetDefinition contactCta() {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("title", "Contáctanos");
        defaults.put("subtitle", "Estamos listos para atenderte.");
        defaults.put("phone", "");
        defaults.put("email", "");
        defaults.put("hours", "Lun – Vie: 8:00 a.m. – 6:00 p.m.");
        defaults.put("address", "");
        defaults.put("ctaLabel", "Escribir ahora");
        defaults.put("ctaUrl", "");

        String template = """
                <aside class="bg-white border border-slate-200 rounded-2xl p-6 shadow-xs">
                  <h3 class="text-lg font-bold text-slate-900">{{config.title}}</h3>
                  {{#if config.subtitle}}<p class="mt-1 text-sm text-slate-600">{{config.subtitle}}</p>{{/if}}
                  <dl class="mt-4 space-y-2.5 text-sm text-slate-700">
                    {{#if config.phone}}<div class="flex items-start gap-2"><dt class="font-semibold text-slate-500 min-w-[70px]">{{labels.phone}}</dt><dd>{{config.phone}}</dd></div>{{/if}}
                    {{#if config.email}}<div class="flex items-start gap-2"><dt class="font-semibold text-slate-500 min-w-[70px]">{{labels.email}}</dt><dd>{{config.email}}</dd></div>{{/if}}
                    {{#if config.hours}}<div class="flex items-start gap-2"><dt class="font-semibold text-slate-500 min-w-[70px]">{{labels.hours}}</dt><dd>{{config.hours}}</dd></div>{{/if}}
                    {{#if config.address}}<div class="flex items-start gap-2"><dt class="font-semibold text-slate-500 min-w-[70px]">{{labels.address}}</dt><dd>{{config.address}}</dd></div>{{/if}}
                  </dl>
                  {{#if config.ctaUrl}}
                  <a href="{{config.ctaUrl}}" class="mt-5 inline-flex w-full items-center justify-center px-4 py-2.5 rounded-xl bg-brand-600 hover:bg-brand-700 text-white text-sm font-semibold transition-colors">{{config.ctaLabel}}</a>
                  {{/if}}
                </aside>
                """;

        return new PageWidgetDefinition(
                "contact-cta",
                "Tarjeta de Contacto / CTA",
                "Conversión",
                "Tarjeta de contacto (legacy — usar Estructura + Plantilla Tarjeta de Contacto).",
                "phone",
                List.of("sidebar", "main", "footer"),
                defaults,
                List.of(
                        ConfigField.text("title", "Título", "Agenda tu valoración"),
                        ConfigField.text("subtitle", "Subtítulo", "Atención personalizada"),
                        ConfigField.text("phone", "Teléfono / WhatsApp", ""),
                        ConfigField.text("email", "Correo electrónico", ""),
                        ConfigField.text("hours", "Horario de atención", ""),
                        ConfigField.text("address", "Dirección", ""),
                        ConfigField.text("ctaLabel", "Texto botón CTA", ""),
                        ConfigField.text("ctaUrl", "URL botón CTA", "")
                ),
                List.of("site.name", "config.title", "config.subtitle", "config.phone", "config.email", "config.hours", "config.address", "config.ctaLabel", "config.ctaUrl"),
                template
        );
    }
}
