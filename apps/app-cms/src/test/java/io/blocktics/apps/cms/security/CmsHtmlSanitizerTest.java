package io.blocktics.apps.cms.security;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CmsHtmlSanitizerTest {

    @Test
    void removesScriptsEventHandlersAndJavascriptUrls() {
        String dirty = "<p onclick=\"steal()\">Hola</p><script>alert(1)</script>"
                + "<a href=\"javascript:alert(1)\">x</a><img src=x onerror=alert(1)>"
                + "<iframe src=\"https://evil.example\"></iframe>";

        String clean = CmsHtmlSanitizer.sanitizeHtml(dirty);

        assertThat(clean).doesNotContainIgnoringCase("script")
                .doesNotContainIgnoringCase("onclick")
                .doesNotContainIgnoringCase("onerror")
                .doesNotContainIgnoringCase("javascript:")
                .doesNotContainIgnoringCase("iframe")
                .contains("Hola");
    }

    /** CVE-2026-71497: nombres de etiqueta terminados en un carácter de control alrededor de texto crudo. */
    @Test
    void malformedRawTextTagsDoNotExposeMarkup() {
        for (String tag : List.of("style", "script", "noscript", "iframe", "xmp", "noembed", "noframes",
                "plaintext", "title", "textarea")) {
            for (String control : List.of("", "\u0000", "\u0001", "\u001f", "\u007f")) {
                String name = tag + control;
                String dirty = "<p>Hola</p><" + name + "><img src=x onerror=alert(1)><script>alert(1)</script></" + name + ">";

                Document clean = Jsoup.parseBodyFragment(CmsHtmlSanitizer.sanitizeHtml(dirty));

                assertThat(clean.select("p").text()).isEqualTo("Hola");
                assertThat(clean.select("[onerror], script, " + tag).not("head > title")).isEmpty();
            }
        }
    }

    @Test
    void keepsEditorialMarkupClassesAndRelativeLinks() {
        String html = "<section class=\"hero\"><h2 id=\"t\">Título</h2>"
                + "<a href=\"/p/contacto\" target=\"_blank\" rel=\"noopener\">Contacto</a>"
                + "<img src=\"/cms/media/a.png\" alt=\"A\" loading=\"lazy\"></section>";

        String clean = CmsHtmlSanitizer.sanitizeHtml(html);

        assertThat(clean).contains("<section class=\"hero\">")
                .contains("id=\"t\"")
                .contains("href=\"/p/contacto\"")
                .contains("src=\"/cms/media/a.png\"")
                .contains("loading=\"lazy\"");
    }

    @Test
    void cssCannotBreakOutOfStyleBlock() {
        String css = ".a{color:red}</sty</stylele><script>alert(1)</script>"
                + ".b{background:url(javascript:alert(1))} @import url(//evil);";

        String clean = CmsHtmlSanitizer.sanitizeCss(css);

        assertThat(clean).doesNotContain("<")
                .doesNotContainIgnoringCase("javascript:")
                .doesNotContainIgnoringCase("@import")
                .contains(".a{color:red}");
    }

    @Test
    void nullAndBlankReturnEmpty() {
        assertThat(CmsHtmlSanitizer.sanitizeHtml(null)).isEmpty();
        assertThat(CmsHtmlSanitizer.sanitizeCss("  ")).isEmpty();
    }
}
