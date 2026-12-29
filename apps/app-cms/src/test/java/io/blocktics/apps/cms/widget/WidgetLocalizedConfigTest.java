package io.blocktics.apps.cms.widget;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class WidgetLocalizedConfigTest {

    private Map<String, Object> config() {
        Map<String, Object> labels = new LinkedHashMap<>(Map.of("title", "Reporte de fallos", "submit", "Enviar"));
        Map<String, Object> cfg = new HashMap<>();
        cfg.put("labels", labels);
        cfg.put("badgeCodes", "donor");
        cfg.put("i18n", Map.of(
                "en", Map.of("labels", Map.of("title", "Bug reports")),
                "pt-BR", Map.of("labels", Map.of("title", "Relatos de falhas"))));
        return cfg;
    }

    @Test
    void appliesBaseLanguageOverridesAndKeepsMissingKeys() {
        Map<String, Object> cfg = config();
        PageWidgetRenderService.applyLocalizedConfig(cfg, "en-US");
        @SuppressWarnings("unchecked") Map<String, Object> labels = (Map<String, Object>) cfg.get("labels");
        assertThat(labels).containsEntry("title", "Bug reports").containsEntry("submit", "Enviar");
        assertThat(cfg).containsEntry("badgeCodes", "donor").doesNotContainKey("i18n");
    }

    @Test
    void prefersExactLocaleAndIgnoresUnknownOnes() {
        Map<String, Object> exact = config();
        PageWidgetRenderService.applyLocalizedConfig(exact, "pt_BR");
        assertThat(((Map<?, ?>) exact.get("labels")).get("title")).isEqualTo("Relatos de falhas");

        Map<String, Object> unknown = config();
        PageWidgetRenderService.applyLocalizedConfig(unknown, "zh");
        assertThat(((Map<?, ?>) unknown.get("labels")).get("title")).isEqualTo("Reporte de fallos");
        assertThat(unknown).doesNotContainKey("i18n");
    }
}
