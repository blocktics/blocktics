package io.blocktics.apps.cms.dto;

import io.blocktics.apps.cms.domain.Page;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Modo oscuro, CTA secundaria, selector de idioma, validación del tema y navPlacement de páginas. */
class SiteThemeChromeOptionsTest {

    @Test
    void colorSchemeDefaultsToLightWithoutToggle() {
        SiteThemeConfig t = SiteThemeConfig.fromMap(Map.of());
        assertThat(t.colorScheme()).isEqualTo("light");
        assertThat(t.colorSchemeToggle()).isFalse();
        assertThat(t.darkModeEnabled()).isFalse();
        assertThat(t.showLocaleSwitcher()).isTrue();
    }

    @Test
    void darkOptionsAreReadSanitizedAndRoundTrip() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("colorScheme", "system");
        m.put("colorSchemeToggle", true);
        m.put("darkSurfaceColor", "#080C14");
        m.put("darkCardColor", "rojo");
        m.put("headerSecondaryCtaLabel", "Iniciar sesión");
        m.put("headerSecondaryCtaUrl", "javascript:alert(1)");
        SiteThemeConfig t = SiteThemeConfig.fromMap(m);
        assertThat(t.darkModeEnabled()).isTrue();
        assertThat(t.darkSurfaceColor()).isEqualTo("#080C14");
        assertThat(t.darkCardColor()).isEqualTo("#111827");
        assertThat(t.headerSecondaryCtaUrl()).isEmpty();
        assertThat(SiteThemeConfig.fromMap(t.toMap())).isEqualTo(t);
    }

    @Test
    void floatingHeaderIsAcceptedAndRoundTrips() {
        SiteThemeConfig t = SiteThemeConfig.fromMap(Map.of("headerLayout", "floating"));
        assertThat(t.headerLayout()).isEqualTo("floating");
        assertThat(SiteThemeConfig.fromMap(t.toMap())).isEqualTo(t);
        assertThat(SiteThemeConfig.validate(Map.of("headerLayout", "floating"))).isEmpty();
        assertThat(SiteThemeConfig.fromMap(Map.of("headerLayout", "otra")).headerLayout())
                .isEqualTo(SiteThemeConfig.fromMap(Map.of()).headerLayout());
    }

    @Test
    void headerScrollDefaultsToCompactAndRoundTrips() {
        assertThat(SiteThemeConfig.fromMap(Map.of()).headerScroll()).isEqualTo("compact");
        assertThat(SiteThemeConfig.fromMap(Map.of("headerScroll", "nada")).headerScroll()).isEqualTo("compact");
        SiteThemeConfig t = SiteThemeConfig.fromMap(Map.of("headerScroll", "logo"));
        assertThat(t.headerScroll()).isEqualTo("logo");
        assertThat(SiteThemeConfig.fromMap(t.toMap())).isEqualTo(t);
        assertThat(SiteThemeConfig.validate(t.toMap())).isEmpty();
    }

    @Test
    void faviconIsOptionalSanitizedAndRoundTrips() {
        assertThat(SiteThemeConfig.fromMap(Map.of()).faviconUrl()).isEmpty();
        assertThat(SiteThemeConfig.fromMap(Map.of("faviconUrl", "javascript:alert(1)")).faviconUrl()).isEmpty();
        SiteThemeConfig t = SiteThemeConfig.fromMap(Map.of("faviconUrl", "/favicon.ico", "logoUrl", "/cms/logo.svg"));
        assertThat(t.faviconUrl()).isEqualTo("/favicon.ico");
        assertThat(t.logoUrl()).isEqualTo("/cms/logo.svg");
        assertThat(SiteThemeConfig.fromMap(t.toMap())).isEqualTo(t);
        assertThat(SiteThemeConfig.validate(t.toMap())).isEmpty();
    }

    @Test
    void customizerKeepsBrandShadesUnlessPrimaryChanges() {
        Map<String, Object> current = Map.of("primaryColor", "#2563eb", "primaryDark", "#1e40af", "primarySoft", "#eff6ff");
        SiteThemeConfig same = SiteThemeConfig.fromCustomizer(Map.of("primaryColor", "#2563EB"), current);
        assertThat(same.primaryDark()).isEqualTo("#1e40af");
        assertThat(same.primarySoft()).isEqualTo("#eff6ff");
        SiteThemeConfig changed = SiteThemeConfig.fromCustomizer(Map.of("primaryColor", "#059669"), current);
        assertThat(changed.primaryDark()).isNotEqualTo("#1e40af");
        assertThat(SiteThemeConfig.fromCustomizer(Map.of("primaryColor", "#2563eb"), null)).isNotNull();
    }

    @Test
    void validateReportsWhatFromMapWouldIgnore() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("preset", "emerald-gold");
        m.put("footerLayout", "minimal");
        m.put("primaryColor", "#00B284");
        m.put("accentColor", "orange");
        m.put("headerColour", "x");
        m.put("headerCtaLabel", "Entrar");
        assertThat(SiteThemeConfig.validate(m))
                .hasSize(4)
                .anyMatch(w -> w.contains("preset"))
                .anyMatch(w -> w.contains("footerLayout") && w.contains("minimal-bar"))
                .anyMatch(w -> w.contains("accentColor"))
                .anyMatch(w -> w.contains("headerColour"));
        assertThat(SiteThemeConfig.validate(SiteThemeConfig.presetOf("modern-indigo").toMap())).isEmpty();
    }

    @Test
    void cyberObsidianPresetSupportsSpotlightAndCyberGridWithoutWarnings() {
        SiteThemeConfig cyber = SiteThemeConfig.presetOf("cyber-obsidian");
        assertThat(cyber.preset()).isEqualTo("cyber-obsidian");
        assertThat(cyber.cardStyle()).isEqualTo("spotlight");
        assertThat(cyber.bgType()).isEqualTo("cyber-grid");
        assertThat(cyber.colorScheme()).isEqualTo("dark");
        assertThat(cyber.darkModeEnabled()).isTrue();
        assertThat(cyber.darkSurfaceColor()).isEqualTo("#08090a");
        assertThat(cyber.darkCardColor()).isEqualTo("#121414");
        assertThat(SiteThemeConfig.validate(cyber.toMap())).isEmpty();
        assertThat(SiteThemeConfig.fromMap(cyber.toMap())).isEqualTo(cyber);
    }

    @Test
    void pageNavPlacementDefaultsToBothAndIsStoredInConfig() {
        Page p = new Page();
        assertThat(p.navPlacement()).isEqualTo("both");
        assertThat(p.showInHeader()).isTrue();
        assertThat(p.showInFooter()).isTrue();

        p.setNavPlacement("footer");
        assertThat(p.getConfig()).containsEntry("navPlacement", "footer");
        assertThat(p.showInHeader()).isFalse();
        assertThat(p.showInFooter()).isTrue();

        p.setNavPlacement("cualquiera");
        assertThat(p.navPlacement()).isEqualTo("both");
        assertThat(p.getConfig()).isNull();
    }
}
