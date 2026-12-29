package io.blocktics.apps.cms.widget;

import io.blocktics.apps.cms.security.CmsHtmlSanitizer;
import io.blocktics.apps.cms.service.BuiltInContentCatalog;
import io.blocktics.platform.widget.PageWidgetDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PageWidgetCatalogAndBuiltInContentTest {

    @Test
    void groupsOnlyActiveDynamicWidgetsByCategoryAndKeepsLegacyLookup() {
        PageWidgetCatalog catalog = new PageWidgetCatalog();

        assertThat(catalog.findAll())
                .extracting(PageWidgetDefinition::code)
                .containsExactly(
                        "site-nav", "breadcrumbs-header", "site-footer",
                        "content-list",
                        "object-list", "object-detail",
                        "workflow-embed",
                        "client-extension"
                );

        Map<String, List<PageWidgetDefinition>> grouped = catalog.findAllGroupedByCategory();
        assertThat(grouped.keySet()).containsExactly(
                "Navegación",
                "Contenido",
                "Datos y Objetos",
                "Interacción y Procesos",
                "Extensibilidad"
        );
        assertThat(grouped.get("Navegación")).hasSize(3);
        assertThat(grouped.get("Contenido")).hasSize(1);
        assertThat(grouped.get("Datos y Objetos")).hasSize(2);
        assertThat(grouped.get("Interacción y Procesos")).hasSize(1);
        assertThat(grouped.get("Extensibilidad")).hasSize(1);

        // Los 6 bloques editoriales ya no salen en findAll(), pero siguen resolviéndose por retrocompatibilidad
        List<String> migratedCodes = List.of(
                "hero-banner", "feature-grid", "split-showcase",
                "pricing-tiers", "faq-accordion", "contact-cta"
        );
        for (String legacyCode : migratedCodes) {
            assertThat(catalog.isLegacy(legacyCode)).isTrue();
            assertThat(catalog.findByCode(legacyCode)).isPresent();
        }
        assertThat(catalog.findAllWithLegacy()).hasSize(14);
    }

    @Test
    void builtInEditorialTemplatesRenderAndSurviveHtmlSanitizer() {
        AdtTemplateEngine engine = new AdtTemplateEngine();
        List<BuiltInContentCatalog.BuiltInStructureSpec> specs = BuiltInContentCatalog.editorialStructures();
        assertThat(specs).hasSize(7);

        // Verificar Banner CTA lado a lado tras sanitización
        BuiltInContentCatalog.BuiltInStructureSpec banner = specs.stream()
                .filter(s -> BuiltInContentCatalog.CODE_BANNER_CTA.equals(s.code()))
                .findFirst()
                .orElseThrow();
        String safeBanner = CmsHtmlSanitizer.sanitizeHtml(engine.render(banner.templateBody(), Map.of(
                "etiqueta", "Full Bleed",
                "titulo", "Banner Moderno",
                "estadistica_1", "< 5 min",
                "estadistica_1_label", "Despliegue",
                "cta_principal_texto", "Demo",
                "cta_principal_url", "/public/blocktics/contacto"
        )));
        assertThat(safeBanner).contains("Banner Moderno", "&lt; 5 min", "Demo", "/public/blocktics/contacto");

        // Verificar FAQ con <details>/<summary> nativo tras sanitización
        BuiltInContentCatalog.BuiltInStructureSpec faq = specs.stream()
                .filter(s -> BuiltInContentCatalog.CODE_FAQ_ACCORDION.equals(s.code()))
                .findFirst()
                .orElseThrow();

        String rawFaq = engine.render(faq.templateBody(), Map.of(
                "etiqueta", "FAQ",
                "titulo", "Preguntas",
                "preguntas", List.of(
                        Map.of("pregunta", "¿Funciona sin JS?", "respuesta", "Sí, usa details y summary.")
                )
        ));
        String safeFaq = CmsHtmlSanitizer.sanitizeHtml(rawFaq);
        assertThat(safeFaq).contains("<details", "<summary", "¿Funciona sin JS?", "Sí, usa details y summary.");

        // Verificar Hero Banner tras sanitización
        BuiltInContentCatalog.BuiltInStructureSpec hero = specs.stream()
                .filter(s -> BuiltInContentCatalog.CODE_HERO_BANNER.equals(s.code()))
                .findFirst()
                .orElseThrow();
        String safeHero = CmsHtmlSanitizer.sanitizeHtml(engine.render(hero.templateBody(), Map.of(
                "titulo", "Hola BlockTics",
                "cta_principal_texto", "Empezar",
                "cta_principal_url", "/public/blocktics/contacto"
        )));
        assertThat(safeHero).contains("Hola BlockTics", "Empezar", "/public/blocktics/contacto");
    }
}
