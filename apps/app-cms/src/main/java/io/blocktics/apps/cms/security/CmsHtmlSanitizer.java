package io.blocktics.apps.cms.security;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.safety.Safelist;

import java.util.regex.Pattern;

/**
 * Sanitiza HTML y CSS editables por usuarios del CMS antes de renderizarlos con {@code th:utext}.
 *
 * <p>Elimina scripts, manejadores de eventos ({@code on*}), {@code javascript:} y elementos
 * activos (iframe, object, embed, form), conservando el marcado estructural y de estilo
 * habitual en contenido editorial. El HTML generado por el propio servidor para widgets
 * (con escape explícito) no pasa por aquí.</p>
 */
public final class CmsHtmlSanitizer {

    private static final String[] GLOBAL_ATTRS = {
            "class", "id", "style", "title", "lang", "dir", "role",
            "aria-label", "aria-hidden", "aria-describedby", "aria-labelledby", "tabindex"
    };

    private static final Safelist SAFELIST = Safelist.relaxed()
            .addTags("section", "article", "header", "footer", "nav", "main", "aside",
                    "figure", "figcaption", "mark", "small", "time", "hr", "picture", "source",
                    "video", "audio", "details", "summary")
            .addAttributes(":all", GLOBAL_ATTRS)
            .addAttributes("a", "target", "rel")
            .addAttributes("img", "loading", "decoding", "srcset", "sizes")
            .addAttributes("source", "src", "srcset", "type", "media")
            .addAttributes("video", "src", "poster", "controls", "muted", "loop", "playsinline", "width", "height")
            .addAttributes("audio", "src", "controls")
            .addAttributes("time", "datetime")
            .addProtocols("img", "src", "http", "https", "data")
            .addProtocols("source", "src", "http", "https")
            .addProtocols("video", "src", "http", "https")
            .addProtocols("video", "poster", "http", "https")
            .addProtocols("audio", "src", "http", "https")
            .addProtocols("a", "href", "tel")
            .preserveRelativeLinks(true);

    /** Base ficticia solo para resolver/validar URLs relativas; se preservan tal cual. */
    private static final String BASE_URI = "https://cms.invalid/";

    private static final Document.OutputSettings OUTPUT = new Document.OutputSettings().prettyPrint(false);

    private static final Pattern CSS_DANGEROUS = Pattern.compile(
            "(?i)(expression\\s*\\(|javascript\\s*:|vbscript\\s*:|-moz-binding|behavior\\s*:|@import)");

    private CmsHtmlSanitizer() {
    }

    public static String sanitizeHtml(String html) {
        if (html == null || html.isBlank()) {
            return "";
        }
        return Jsoup.clean(html, BASE_URI, SAFELIST, OUTPUT);
    }

    /**
     * Sanitiza CSS que se inserta dentro de un bloque {@code <style>}. Elimina cualquier
     * {@code <} (impide cerrar el bloque e inyectar marcado) y construcciones CSS ejecutables.
     */
    public static String sanitizeCss(String css) {
        if (css == null || css.isBlank()) {
            return "";
        }
        String noTags = css.replace("<", "").replace("\u0000", "");
        return CSS_DANGEROUS.matcher(noTags).replaceAll("/*blocked*/");
    }
}
