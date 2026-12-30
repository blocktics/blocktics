package io.blocktics.core.web;

import io.blocktics.auth.repository.InstanceRepository;
import io.blocktics.core.platform.PlatformAPIImpl;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.SiteContextProvider;
import io.blocktics.platform.api.SiteSummary;
import io.blocktics.platform.api.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.servlet.HandlerMapping;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminContextAdviceTest {

    private final UUID instanceId = UUID.randomUUID();
    private final SiteSummary alfa = new SiteSummary(UUID.randomUUID(), instanceId, "Alfa", "alfa", null, true);
    private final SiteSummary beta = new SiteSummary(UUID.randomUUID(), instanceId, "Beta", "beta", null, true);
    private AdminContextAdvice advice;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        PlatformAPI platform = mock(PlatformAPI.class);
        when(platform.currentTenant()).thenReturn(new TenantContext(instanceId, "localhost", null));
        SiteContextProvider sites = mock(SiteContextProvider.class);
        when(sites.findSitesForInstance(instanceId)).thenReturn(List.of(alfa, beta));
        ObjectProvider<SiteContextProvider> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(sites);
        advice = new AdminContextAdvice(platform, mock(InstanceRepository.class), provider);
    }

    private ExtendedModelMap visit(String uri, String siteCode, UUID sessionSite) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        if (siteCode != null) {
            request.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, Map.of("siteCode", siteCode));
        }
        request.getSession().setAttribute(PlatformAPIImpl.SESSION_ACTIVE_SITE_ID, sessionSite);
        ExtendedModelMap model = new ExtendedModelMap();
        advice.populateAdminContext(request, new TestingAuthenticationToken("ana", null, "ROLE_ADMIN"), model);
        assertThat(request.getSession().getAttribute(PlatformAPIImpl.SESSION_ACTIVE_SITE_ID))
            .as("ver una página no cambia la sesión").isEqualTo(sessionSite);
        return model;
    }

    @Test
    void panelShowsTheSiteOfThePageBeingViewed() {
        assertThat(visit("/private/beta/inicio", "beta", alfa.id()))
            .containsEntry("shellActiveSite", beta).containsEntry("panelSiteSwitch", beta.id());
        assertThat(visit("/public/beta", "beta", SiteSummary.GLOBAL_SCOPE_ID))
            .containsEntry("isGlobalScope", false).containsEntry("panelSiteSwitch", beta.id());
    }

    @Test
    void nothingToSwitchWhenItIsAlreadyTheActiveSite() {
        assertThat(visit("/private/beta/inicio", "beta", beta.id()))
            .containsEntry("shellActiveSite", beta).doesNotContainKey("panelSiteSwitch");
    }

    @Test
    void adminScreensAndUnknownSitesKeepTheSessionSite() {
        assertThat(visit("/admin/cms/pages", null, beta.id()))
            .containsEntry("shellActiveSite", beta).doesNotContainKey("panelSiteSwitch");
        assertThat(visit("/public/ajeno", "ajeno", beta.id()))
            .containsEntry("shellActiveSite", beta).doesNotContainKey("panelSiteSwitch");
    }
}
