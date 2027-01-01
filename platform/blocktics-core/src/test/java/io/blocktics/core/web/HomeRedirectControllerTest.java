package io.blocktics.core.web;

import io.blocktics.platform.api.LoginBrandingProvider;
import java.util.Optional;
import io.blocktics.auth.domain.Instance;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.domain.UserSiteRole;
import io.blocktics.auth.repository.UserSiteRoleRepository;
import io.blocktics.platform.api.SiteContextProvider;
import io.blocktics.platform.api.SiteSummary;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class HomeRedirectControllerTest {

    private final UUID instanceId = UUID.randomUUID();
    private final UUID kiosco = UUID.randomUUID();
    private final UserSiteRoleRepository siteRoles = mock(UserSiteRoleRepository.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<SiteContextProvider> provider = mock(ObjectProvider.class);
    private final HomeRedirectController controller = new HomeRedirectController(siteRoles, provider);

    private UsernamePasswordAuthenticationToken login(User user, String... authorities) {
        return new UsernamePasswordAuthenticationToken(user, null, AuthorityUtils.createAuthorityList(authorities));
    }

    private User user() {
        User u = new User();
        u.setId(UUID.randomUUID());
        Instance i = new Instance();
        i.setId(instanceId);
        u.setInstance(i);
        return u;
    }

    @Test
    void panelUsersGoToThePanel() {
        assertThat(controller.home(login(user(), "ROLE_EDITOR"))).isEqualTo("redirect:/admin/dashboard");
        assertThat(controller.home(login(user(), "ROLE_GERENCIA", "objects:pedido:read"))).isEqualTo("redirect:/admin/dashboard");
    }

    @Test
    void siteRoleUsersGoToTheirSitePrivatePages() {
        User u = user();
        UserSiteRole role = mock(UserSiteRole.class);
        when(role.getSiteId()).thenReturn(kiosco);
        when(siteRoles.findByUserIdAndInstanceId(u.getId(), instanceId)).thenReturn(List.of(role));
        SiteContextProvider sites = mock(SiteContextProvider.class);
        when(provider.getIfAvailable()).thenReturn(sites);
        when(sites.findSitesForInstance(instanceId)).thenReturn(List.of(
            new SiteSummary(UUID.randomUUID(), instanceId, "Grupo", "grupo", null, true, false),
            new SiteSummary(kiosco, instanceId, "KIOSCO", "kiosco", null, true, false)));

        assertThat(controller.home(login(u, "ROLE_ENCARGADO", "INSTANCE_" + instanceId))).isEqualTo("redirect:/private/kiosco");
    }

    @Test
    @SuppressWarnings("unchecked")
    void businessUsersGoToTheMainPrivateAreaWhenItIsAnApp() {
        ObjectProvider<io.blocktics.platform.api.LoginBrandingProvider> brandingProvider = mock(ObjectProvider.class);
        io.blocktics.platform.api.LoginBrandingProvider branding = mock(io.blocktics.platform.api.LoginBrandingProvider.class);
        when(brandingProvider.getIfAvailable()).thenReturn(branding);
        when(branding.forHost(null)).thenReturn(java.util.Optional.of(new io.blocktics.platform.api.LoginBrandingProvider.Branding(
            "Grupo", "", "#000000", "#000000", "#ffffff", "Inter", "/public/grupo")));
        controller.setBranding(brandingProvider);

        assertThat(controller.home(login(user(), "ROLE_GERENCIA", "objects:pedido:read"))).isEqualTo("redirect:/private/grupo");
        // El equipo de la plataforma sigue yendo al panel
        assertThat(controller.home(login(user(), "ROLE_ADMIN"))).isEqualTo("redirect:/admin/dashboard");
        assertThat(controller.home(login(user(), "ROLE_EDITOR"))).isEqualTo("redirect:/admin/dashboard");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aBrandedLoginAloneDoesNotSendBusinessUsersToThePrivateArea() {
        ObjectProvider<LoginBrandingProvider> brandingProvider = mock(ObjectProvider.class);
        when(brandingProvider.getIfAvailable()).thenReturn(host -> Optional.of(new LoginBrandingProvider.Branding(
            "Grupo", "", "#000000", "#000000", "#ffffff", "Inter", "/public/grupo", false, null)));
        controller.setBranding(brandingProvider);

        assertThat(controller.home(login(user(), "ROLE_GERENCIA", "objects:pedido:read"))).isEqualTo("redirect:/admin/dashboard");
    }

    @Test
    void othersGoToTheHomePage() {
        assertThat(controller.home(login(user(), "ROLE_CLIENTE"))).isEqualTo("redirect:/");
    }
}
