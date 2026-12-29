package io.blocktics.apps.cms.dto;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SiteThemePrivateLayoutTest {

    @Test
    void privateLayoutDefaultsToSiteAndAcceptsApp() {
        assertThat(SiteThemeConfig.fromMap(Map.of()).privateApp()).isFalse();
        assertThat(SiteThemeConfig.fromMap(Map.of("privateLayout", "app")).privateApp()).isTrue();
        assertThat(SiteThemeConfig.fromMap(Map.of("privateLayout", "otra")).privateLayout()).isEqualTo("site");
        assertThat(SiteThemeConfig.fromMap(Map.of("privateLayout", "app")).toMap()).containsEntry("privateLayout", "app");
    }
}
