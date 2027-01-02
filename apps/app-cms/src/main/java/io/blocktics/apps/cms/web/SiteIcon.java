package io.blocktics.apps.cms.web;

import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.dto.SiteThemeConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;
import org.springframework.util.DigestUtils;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Dirección del icono de pestaña de un sitio (RULE-THEME-002). Los navegadores guardan el icono durante días, así que
 * a los archivos propios se les añade una versión que sale de su contenido: al cambiar el archivo cambia la dirección.
 */
@Component
public class SiteIcon {

    private static final long CHECK_EVERY = Duration.ofSeconds(30).toNanos();

    private record Version(String value, long checkedAt) {}

    private final ResourceLoader resources;
    private final List<String> locations;
    private final Map<String, Version> versions = new ConcurrentHashMap<>();

    public SiteIcon(ResourceLoader resources,
                    @Value("${spring.web.resources.static-locations:classpath:/META-INF/resources/,classpath:/resources/,"
                        + "classpath:/static/,classpath:/public/}") List<String> locations) {
        this.resources = resources;
        this.locations = locations;
    }

    /** {@code null} = sin etiqueta: el navegador pide {@code /favicon.ico} por su cuenta. */
    public String href(Site site) {
        String url = SiteThemeConfig.fromSite(site).faviconUrl();
        if (url.isEmpty()) return null;
        // Otro dominio, o una dirección que ya trae su versión
        if (!url.startsWith("/") || url.startsWith("//") || url.contains("?") || url.contains("#")) return url;
        Version known = versions.get(url);
        if (known == null || System.nanoTime() - known.checkedAt() > CHECK_EVERY) {
            known = new Version(versionOf(url), System.nanoTime());
            versions.put(url, known);
        }
        return known.value().isEmpty() ? url : url + "?v=" + known.value();
    }

    /** Vacío si no es un archivo estático: los de Documentos y Multimedia ya cambian de dirección al subirlos de nuevo. */
    private String versionOf(String url) {
        if (url.contains("..") || url.contains("\\") || url.contains("%")) return "";
        for (String location : locations) {
            String folder = location.trim();
            Resource file = resources.getResource((folder.endsWith("/") ? folder : folder + "/") + url.substring(1));
            if (!file.isReadable()) continue;
            try (InputStream in = file.getInputStream()) {
                return DigestUtils.md5DigestAsHex(in).substring(0, 8);
            } catch (IOException e) {
                return "";
            }
        }
        return "";
    }
}
