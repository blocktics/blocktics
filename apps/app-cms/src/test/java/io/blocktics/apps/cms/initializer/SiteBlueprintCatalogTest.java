package io.blocktics.apps.cms.initializer;

import io.blocktics.apps.cms.dto.SiteThemeConfig;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SiteBlueprintCatalogTest {

    @Test
    void catalogProvidesTop3BlueprintsForAll4Verticals() {
        SiteBlueprintCatalog catalog = new SiteBlueprintCatalog();

        assertThat(catalog.findAll()).hasSize(12);
        assertThat(catalog.findByVertical("CLINICA")).hasSize(3);
        assertThat(catalog.findByVertical("MARKETPLACE")).hasSize(3);
        assertThat(catalog.findByVertical("ACADEMICO")).hasSize(3);
        assertThat(catalog.findByVertical("EMPRESARIAL")).hasSize(3);
    }

    @Test
    void siteThemeConfigSupports9PresetsAndCustomColorOverrides() {
        assertThat(SiteThemeConfig.allPresets()).hasSize(9);
        assertThat(SiteThemeConfig.allPresets())
                .extracting(SiteThemeConfig::preset)
                .contains("cyber-obsidian");

        SiteThemeConfig custom = SiteThemeConfig.withOverrides(
                "clinical-teal", "#2563eb", "#f97316", "#ffffff", "glass"
        );
        assertThat(custom.primaryColor()).isEqualTo("#2563eb");
        assertThat(custom.accentColor()).isEqualTo("#f97316");
        assertThat(custom.surfaceColor()).isEqualTo("#ffffff");
        assertThat(custom.primaryDark()).startsWith("#").hasSize(7);
        assertThat(custom.primarySoft()).startsWith("#").hasSize(7);
    }

    @Test
    void siteThemeConfigParsesLayoutTokensLogoAndSanitizesCss() {
        SiteThemeConfig parsed = SiteThemeConfig.fromMap(java.util.Map.of(
                "preset", "modern-indigo",
                "headerLayout", "sidebar-left",
                "headerStyle", "dark",
                "containerWidth", "wide",
                "cardStyle", "glass",
                "borderRadius", "3xl",
                "footerLayout", "cta-band",
                "logoUrl", "/cms/logo.png",
                "customCss", "h1 { color: red; }</style><script>alert(1)</script>"
        ));

        assertThat(parsed.headerLayout()).isEqualTo("sidebar-left");
        assertThat(parsed.headerStyle()).isEqualTo("dark");
        assertThat(parsed.containerMaxWidthClass()).isEqualTo("max-w-7xl");
        assertThat(parsed.cardStyle()).isEqualTo("glass");
        assertThat(parsed.radiusCssValue()).isEqualTo("1.5rem");
        assertThat(parsed.footerLayout()).isEqualTo("cta-band");
        assertThat(parsed.logoUrl()).isEqualTo("/cms/logo.png");
        assertThat(parsed.customCss()).doesNotContain("</style>").doesNotContain("<script>");
    }
}
