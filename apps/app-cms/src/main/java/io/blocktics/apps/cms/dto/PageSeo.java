package io.blocktics.apps.cms.dto;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Lectura tolerante de {@code pages.seo_data} (JSON con title, description, keywords e image).
 * El panel lo edita como formulario (ADR-0056); la página pública lo usa en sus metaetiquetas.
 * Un JSON vacío o inválido da campos vacíos, nunca un error.
 */
public record PageSeo(String title, String description, String keywords, String image) {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final PageSeo EMPTY = new PageSeo("", "", "", "");

    public static PageSeo parse(String seoData) {
        if (seoData == null || seoData.isBlank()) return EMPTY;
        try {
            JsonNode node = MAPPER.readTree(seoData);
            if (node == null || !node.isObject()) return EMPTY;
            return new PageSeo(text(node, "title"), text(node, "description"), text(node, "keywords"), text(node, "image"));
        } catch (Exception e) {
            return EMPTY;
        }
    }

    /** Los datos SEO de un contenido con página propia. */
    public static PageSeo of(String title, String description, String keywords) {
        return new PageSeo(clean(title), clean(description), clean(keywords), "");
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v != null && v.isValueNode() ? v.asString("").trim() : "";
    }

    public boolean hasTitle() { return !title.isEmpty(); }
    public boolean hasDescription() { return !description.isEmpty(); }
    public boolean hasKeywords() { return !keywords.isEmpty(); }
}
