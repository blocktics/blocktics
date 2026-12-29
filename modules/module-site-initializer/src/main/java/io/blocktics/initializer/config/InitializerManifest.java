package io.blocktics.initializer.config;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Map;

/**
 * Representación de {@code manifest.json} dentro del directorio externo del initializer
 * (por ejemplo {@code /app/initializer/manifest.json} en cada workspace de negocio).
 *
 * Las variables de entorno ({@link InitializerProperties}) siempre tienen prioridad sobre
 * este archivo, permitiendo versionar el blueprint en Git y pasar secretos por {@code .env}.
 *
 * {@code sites}: en un initializer multi-sitio (una subcarpeta con {@code site.json} por sitio), orden en que
 * se aplican los sitios. Ver {@code io.blocktics.platform.initializer.InitializerSites}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record InitializerManifest(
        String blueprintId,
        String siteName,
        String organizationName,
        String domain,
        String description,
        String locale,
        String timezone,
        Boolean loadDemoData,
        List<String> apps,
        Map<String, Object> attributes,
        List<String> sites
) {
    public static InitializerManifest empty() {
        return new InitializerManifest(null, null, null, null, null, null, null, null, List.of(), Map.of(), List.of());
    }
}
