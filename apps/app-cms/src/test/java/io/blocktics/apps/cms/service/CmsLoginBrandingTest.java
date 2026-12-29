package io.blocktics.apps.cms.service;

import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.repository.SiteRepository;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CmsLoginBrandingTest {

    private final SiteRepository repo = mock(SiteRepository.class);
    private final CmsLoginBranding branding = new CmsLoginBranding(repo);

    private static Site site(String code, String domain, boolean isDefault, String privateLayout) {
        Site s = new Site();
        s.setCode(code);
        s.setName(code.toUpperCase());
        s.setDomain(domain);
        s.setStatus(Site.SiteStatus.ACTIVE);
        Map<String, Object> theme = new HashMap<>();
        theme.put("primaryColor", "#C2237A");
        theme.put("logoUrl", "/cms/" + code + "/logo.png");
        if (privateLayout != null) theme.put("privateLayout", privateLayout);
        Map<String, Object> config = new HashMap<>();
        config.put("theme", theme);
        config.put("isDefault", isDefault);
        s.setConfig(config);
        return s;
    }

    @Test
    void usesTheHostSiteOrTheMainSiteOnlyWhenItsPrivateAreaIsAnApp() {
        Site portal = site("portal", "portal.test", true, "app");
        Site brand = site("kiosco", "kiosco.test", false, "app");
        Site plain = site("otro", "otro.test", false, null);
        when(repo.findAll()).thenReturn(List.of(portal, brand, plain));

        assertThat(branding.forHost("kiosco.test")).get().satisfies(b -> {
            assertThat(b.name()).isEqualTo("KIOSCO");
            assertThat(b.primary()).isEqualToIgnoringCase("#C2237A");
            assertThat(b.publicUrl()).isEqualTo("/public/kiosco");
        });
        assertThat(branding.forHost("localhost")).get().extracting(b -> b.name()).isEqualTo("PORTAL");
        assertThat(branding.forHost("otro.test")).isEmpty();
    }

    @Test
    void noBrandingWhenTheMainSiteKeepsTheSiteLayout() {
        when(repo.findAll()).thenReturn(List.of(site("portal", null, true, "site")));
        assertThat(branding.forHost("localhost")).isEmpty();
    }
}
