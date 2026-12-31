package io.blocktics.apps.cms.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Texto de {@code <meta name="generator">} en los sitios (RULE-PAGE-006). Nunca incluye la versión: diría a un
 * atacante qué fallos conocidos probar.
 */
@Component
public class SiteGenerator {

    private final boolean enabled;
    private final String brandUrl;

    public SiteGenerator(@Value("${blocktics.brand.generator:true}") boolean enabled,
                         @Value("${blocktics.brand.url:}") String brandUrl) {
        this.enabled = enabled;
        this.brandUrl = brandUrl;
    }

    /** {@code null} = sin etiqueta. */
    public String content() {
        if (!enabled) return null;
        return brandUrl.isBlank() ? "BlockTics" : "BlockTics (" + brandUrl + ")";
    }
}
