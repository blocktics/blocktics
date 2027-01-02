package io.blocktics.apps.cms.initializer;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Especificaciones JSON declarativas consumidas por {@link CmsDeclarativeSiteInitializerHandler}:
 *   - {@code site.json}
 *   - {@code display-templates.json}
 *   - {@code structures.json} / {@code content-templates.json}
 *   - {@code objects.json}         (Objetos Dinámicos y relaciones)
 *   - {@code workflows.json}       (Flujos de Trabajo)
 *   - {@code object-entries.json}  (registros iniciales de objetos)
 *   - {@code contents.json}
 *   - {@code pages.json}
 *
 * Formato documentado en {@code docs/guides/site-initializer-declarativo.md}.
 */
public final class CmsInitializerSpecs {

    private CmsInitializerSpecs() {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SiteSpec(
            String code,
            String name,
            String domain,
            String description,
            String locale,
            Boolean isDefault,
            String homePageSlug,
            Map<String, Object> theme,
            List<String> supportedLocales,  // idiomas del sitio (el primero o `locale` es el principal)
            // textos del tema por idioma: { "en": { "headerCtaLabel": "Log in" } } (ver SiteThemeConfig.TRANSLATABLE_KEYS)
            Map<String, Map<String, Object>> themeTranslations
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MediaSpec(
            String code,
            String file,
            String altText,
            Boolean shared
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DisplayTemplateSpec(
            String widgetCode,
            String code,
            String name,
            String description,
            String templateBody,
            Boolean isDefault
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record StructureSpec(
            String code,
            String name,
            String description,
            Boolean global,
            List<Map<String, Object>> fields
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ContentTemplateSpec(
            String code,
            String name,
            String structureCode,
            String description,
            Boolean global,
            String templateBody,
            Boolean isDefault
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ContentSpec(
            String slug,
            String title,
            String category,
            String excerpt,
            String body,
            String featuredImageUrl,
            Integer orderIndex,
            Boolean demoOnly,
            String structureCode,
            String templateCode,
            Map<String, Object> data,
            Map<String, ContentTranslationSpec> translations,  // por idioma: { "en": { title, excerpt, body, data } }
            String visibleFrom,     // vigencia: "2027-12-01" (RULE-CONTENT-007)
            String visibleUntil,
            Boolean visibleYearly
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ContentTranslationSpec(
            String title,
            String excerpt,
            String body,
            Map<String, Object> data
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PageSpec(
            String slug,
            String parentSlug,
            String title,
            String description,
            Boolean isPublic,
            Integer orderIndex,
            String containerWidth,
            String columnSplit,
            Integer mainRatio,
            Map<String, List<ZoneItemSpec>> zones,
            List<SectionSpec> sections,
            String accessPermission,  // ADR-0057: permiso que exige la página privada
            String navPlacement,      // both (defecto) | header | footer | none — dónde se enlaza en el chrome
            Map<String, PageTranslationSpec> translations,  // por idioma: { "en": { title, description, seo } }
            PageSeoSpec seo
    ) {}

    /** Datos para buscadores y redes (RULE-SEO-002); {@code image} admite {@code media:archivo.jpg}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PageSeoSpec(
            String title,
            String description,
            String keywords,
            String image
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PageTranslationSpec(
            String title,
            String description,
            PageSeoSpec seo
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SectionSpec(
            String id,
            String name,
            String width,           // "full" | "contained"
            String contentWidth,    // "narrow" | "boxed" | "wide" | "full"
            String columns,         // porcentajes por columna (1 a 6, mínimo 10): "100" | "50-50" | "67-33" | "38-62" | "20-50-30" ...
            String paddingY,        // "none" | "sm" | "md" | "lg" | "xl"
            String gap,             // "sm" | "md" | "lg"
            String cardChrome,      // "inherit" | "transparent" | "card"
            SectionBackgroundSpec background,
            List<List<ZoneItemSpec>> slots,
            String visibleFrom,     // vigencia: "2027-12-01" (RULE-CONTENT-007)
            String visibleUntil,
            Boolean visibleYearly,
            List<List<RowSpec>> rows // filas por columna, en el orden de slots; una columna con filas deja su slot vacío
    ) {
        /** Todas las listas de bloques, también las de las filas. */
        List<List<ZoneItemSpec>> allSlots() {
            List<List<ZoneItemSpec>> all = new ArrayList<>();
            if (slots != null) all.addAll(slots);
            if (rows != null) {
                rows.stream().filter(Objects::nonNull).flatMap(List::stream)
                        .filter(row -> row != null && row.slots() != null).forEach(row -> all.addAll(row.slots()));
            }
            return all;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RowSpec(
            String columns,         // como en la sección: "100" | "50-50" ...
            List<List<ZoneItemSpec>> slots
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SectionBackgroundSpec(
            String type,            // "transparent" | "solid" | "gradient" | "gradient-animated" | "image"
            String color,
            String gradientFrom,
            String gradientVia,
            String gradientTo,
            String gradientDirection,
            String gradientSpeed,
            String imageUrl,
            String overlayColor,
            Integer overlayOpacity,
            String textTone         // "auto" | "dark" | "light"
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ZoneItemSpec(
            String type,                 // "widget" | "content"
            String widgetCode,           // requerido cuando type = "widget"
            String displayTemplateCode,  // opcional: código del ADT creado en display-templates.json
            String title,
            String category,
            String contentSlug,          // requerido cuando type = "content"
            Map<String, Object> config
    ) {}

    // ── Objetos Dinámicos y Flujos (ADR-0055, micro-apps) ───────────────────────────────

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ObjectDefinitionSpec(
            String code,
            String name,
            String pluralName,
            String description,
            List<Map<String, Object>> fields,       // mismo formato que el editor de objetos; repeatable admite "fields" (subcampos)
            List<ObjectRelationshipSpec> relationships,
            String scope,                            // "site": registros por sitio; vacío o "instance": de toda la instancia
            Map<String, Object> adminView            // vista de gestión en el panel (solo si el objeto no tiene una)
    ) {
        public boolean siteScoped() {
            return scope != null && "site".equalsIgnoreCase(scope.trim());
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ObjectRelationshipSpec(
            String name,
            String label,
            @JsonAlias({"targetCode", "targetObject"}) String target,  // código del objeto destino
            String type                              // ONE_TO_MANY (defecto) | MANY_TO_MANY
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record WorkflowSpecJson(
            String slug,
            String code,
            String name,
            String description,
            String category,
            String status,                           // PUBLISHED (defecto) | DRAFT
            @JsonAlias("settings") JsonNode settingsJson,   // objeto JSON o texto JSON
            List<WorkflowStepSpecJson> steps
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record WorkflowStepSpecJson(
            String stepKey,
            String title,
            String stepType,                         // SCREEN_FORM (defecto) | SCREEN_MESSAGE | ACTION_LOGIC | ...
            Integer orderIndex,
            @JsonAlias("schema") JsonNode schemaData,                   // objeto JSON o texto JSON
            @JsonAlias("transitionsJson") JsonNode transitions          // objeto JSON o texto JSON
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ObjectEntriesSpec(
            String objectCode,
            String keyField,                         // opcional: evita duplicados por este campo
            Boolean demoOnly,
            List<Map<String, Object>> entries,       // registros en línea
            String file,                             // o ruta relativa a un JSON con la lista de registros
            String siteField                         // opcional: campo cuyo valor es el código del sitio de cada registro
    ) {}

    /** {@code dashboards.json}: tableros del panel (se crean solo si no existe uno con ese código). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DashboardSpecJson(
            String code,
            String name,
            String description,
            String scope,                            // "site" (sitio activo) o "global" (todos los sitios)
            Boolean menu,                            // entrada en «Gestión del Sitio» (por defecto sí)
            List<Map<String, Object>> blocks
    ) {}
}
