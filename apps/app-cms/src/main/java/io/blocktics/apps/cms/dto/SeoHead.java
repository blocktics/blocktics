package io.blocktics.apps.cms.dto;

import java.util.Map;

/**
 * Etiquetas de buscadores y redes de una página pública (RULE-SEO-001 y RULE-SEO-002). Todas las direcciones son absolutas.
 *
 * @param canonicalUrl dirección principal de la página en el idioma que se muestra
 * @param alternates   idioma → dirección; vacío si el sitio tiene un solo idioma
 * @param defaultUrl   dirección sin idioma, para {@code hreflang="x-default"}
 * @param type         {@code website} o {@code article}
 * @param imageUrl     imagen al compartir, o {@code null}
 */
public record SeoHead(String canonicalUrl, Map<String, String> alternates, String defaultUrl, String type, String imageUrl) {}
