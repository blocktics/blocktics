package io.blocktics.apps.cms.web;

import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.dto.SiteThemeConfig;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Chrome público por idioma: tema traducible, textos fijos y títulos del menú. */
class CmsChromeI18nTest {

    private static Site siteWithThemeI18n() {
        Map<String, Object> cfg = new LinkedHashMap<>();
        cfg.put("theme", Map.of("headerCtaLabel", "Iniciar sesión", "headerCtaUrl", "/login", "primaryColor", "#00C896"));
        cfg.put("themeI18n", Map.of(
                "en", Map.of("headerCtaLabel", "Log in", "primaryColor", "#FF0000"),
                "pt-BR", Map.of("headerCtaLabel", "Entrar")));
        Site site = new Site();
        site.setConfig(cfg);
        return site;
    }

    @Test
    void themeTranslatesOnlyTextKeysWithLanguageFallback() {
        Site site = siteWithThemeI18n();
        SiteThemeConfig en = SiteThemeConfig.fromSite(site, "en-US");
        assertThat(en.headerCtaLabel()).isEqualTo("Log in");
        assertThat(en.headerCtaUrl()).isEqualTo("/login");
        assertThat(en.primaryColor()).isEqualToIgnoringCase("#00C896");   // los colores no se traducen

        assertThat(SiteThemeConfig.fromSite(site, "pt-BR").headerCtaLabel()).isEqualTo("Entrar");
        assertThat(SiteThemeConfig.fromSite(site, "fr").headerCtaLabel()).isEqualTo("Iniciar sesión");
        assertThat(SiteThemeConfig.fromSite(site, "es-CO").headerCtaLabel()).isEqualTo("Iniciar sesión");
    }

    @Test
    void chromeLabelsResolveByBaseLanguageWithSpanishFallback() {
        assertThat(CmsChromeLabels.forLocale("en").get("rights")).isEqualTo("All rights reserved.");
        assertThat(CmsChromeLabels.forLocale("pt-BR").get("admin")).isEqualTo("Acesso admin");
        assertThat(CmsChromeLabels.forLocale("zh").get("menu")).isEqualTo("菜单");
        assertThat(CmsChromeLabels.forLocale("de").get("rights")).isEqualTo("Todos los derechos reservados.");
        assertThat(CmsChromeLabels.forLocale(null).get("admin")).isEqualTo("Acceso Admin");
    }

    @Test
    void navNodesTakeTranslatedTitlesBySlugIncludingChildren() {
        Map<String, Object> child = new LinkedHashMap<>(Map.of("slug", "terminos", "title", "Términos"));
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("slug", "acerca");
        root.put("title", "Acerca");
        root.put("children", new ArrayList<>(List.of(child)));
        Map<String, Object> untouched = new LinkedHashMap<>(Map.of("slug", "bugs", "title", "Bugs"));

        CmsPageViewController.localizeNavNodes(List.of(root, untouched), Map.of("acerca", "About", "terminos", "Terms"));

        assertThat(root.get("title")).isEqualTo("About");
        assertThat(child.get("title")).isEqualTo("Terms");
        assertThat(untouched.get("title")).isEqualTo("Bugs");
    }
}
