package io.blocktics.permissions.access;

import io.blocktics.auth.domain.Permission;
import io.blocktics.auth.domain.Role;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.domain.UserSiteRole;
import io.blocktics.auth.repository.UserSiteRoleRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.SiteContextProvider;
import io.blocktics.platform.api.SiteSummary;
import io.blocktics.platform.api.TenantContext;
import io.blocktics.platform.event.AccessChangedEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccessServiceImplTest {

    private static final UUID INSTANCE = UUID.randomUUID();
    private static final UUID SITE_A = UUID.randomUUID();
    private static final UUID SITE_B = UUID.randomUUID();

    @Mock private PlatformAPI platformAPI;
    @Mock private UserSiteRoleRepository userSiteRoleRepository;
    @Mock private ObjectProvider<SiteContextProvider> siteContextProviderRef;
    @Mock private SiteContextProvider siteContextProvider;

    private AccessServiceImpl access;
    private User user;

    @BeforeEach
    void setUp() {
        access = new AccessServiceImpl(platformAPI, userSiteRoleRepository, siteContextProviderRef);
        user = new User();
        user.setId(UUID.randomUUID());
        lenient().when(platformAPI.currentTenant()).thenReturn(new TenantContext(INSTANCE, null, null));
        lenient().when(siteContextProviderRef.getIfAvailable()).thenReturn(siteContextProvider);
        lenient().when(siteContextProvider.findSitesForInstance(INSTANCE)).thenReturn(List.of(
            SiteSummary.global(INSTANCE),
            new SiteSummary(SITE_A, INSTANCE, "A", "a", null, true),
            new SiteSummary(SITE_B, INSTANCE, "B", "b", null, true)));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    private void loginWith(String... authorities) {
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(user, null, AuthorityUtils.createAuthorityList(authorities)));
    }

    private static Permission permission(String name, boolean bySite) {
        Permission p = new Permission();
        p.setId(UUID.randomUUID());
        p.setName(name);
        p.setScopes(bySite ? "INSTANCE,SITE" : "INSTANCE");
        return p;
    }

    private void siteRole(UUID siteId, Permission... permissions) {
        Role role = new Role();
        role.setId(UUID.randomUUID());
        role.setName("ENCARGADO_TIENDA");
        role.setScope(Role.RoleScope.SITE);
        role.setPermissions(Arrays.asList(permissions));
        when(userSiteRoleRepository.findByUserIdAndInstanceIdWithPermissions(user.getId(), INSTANCE))
            .thenReturn(List.of(new UserSiteRole(INSTANCE, user.getId(), siteId, role)));
    }

    @Test
    void anonymousCannotDoAnything() {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
            "k", "anon", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
        assertThat(access.can("cms:pages:read", SITE_A)).isFalse();
        assertThat(access.sitesWhere("cms:pages:read")).isEmpty();
    }

    @Test
    void adminsCanEverythingInEverySite() {
        loginWith("ROLE_ADMIN");
        assertThat(access.can("objects:pedido:update", SITE_A)).isTrue();
        assertThat(access.can("anything:at:all")).isTrue();
        assertThat(access.sitesWhere("objects:pedido:read")).containsExactly(SITE_A, SITE_B);
        verify(userSiteRoleRepository, never()).findByUserIdAndInstanceIdWithPermissions(any(), any());
    }

    @Test
    void adminDoesNotGetSuperAdminOnlyPermissions() {
        loginWith("ROLE_ADMIN");
        assertThat(access.can("system:admin")).isFalse();
        assertThat(access.can("instance:delete")).isFalse();
        loginWith("ROLE_SUPER_ADMIN");
        assertThat(access.can("system:admin")).isTrue();
    }

    @Test
    void globalRolePermissionAppliesToAllSites() {
        loginWith("ROLE_EDITOR", "cms:pages:write");
        assertThat(access.can("cms:pages:write", SITE_B)).isTrue();
        assertThat(access.can("cms:pages:write", null)).isTrue();
        assertThat(access.sitesWhere("cms:pages:write")).containsExactly(SITE_A, SITE_B);
    }

    @Test
    void siteRoleOnlyAppliesToItsSite() {
        loginWith("ROLE_VIEWER");
        siteRole(SITE_A, permission("objects:pedido:update", true));

        assertThat(access.can("objects:pedido:update", SITE_A)).isTrue();
        assertThat(access.can("objects:pedido:update", SITE_B)).isFalse();
        assertThat(access.can("objects:pedido:update", null)).isFalse();
        assertThat(access.can("objects:pedido:update", SiteSummary.GLOBAL_SCOPE_ID)).isFalse();
        assertThat(access.sitesWhere("objects:pedido:update")).containsExactly(SITE_A);
    }

    @Test
    void siteRoleIgnoresInstanceOnlyPermissions() {
        loginWith("ROLE_VIEWER");
        siteRole(SITE_A, permission("cms:templates:write", false));

        assertThat(access.can("cms:templates:write", SITE_A)).isFalse();
        assertThat(access.sitesWhere("cms:templates:write")).isEmpty();
    }

    @Test
    void canWithoutSiteUsesTheActiveSiteOfTheSession() {
        loginWith("ROLE_VIEWER");
        siteRole(SITE_A, permission("objects:pedido:read", true));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.getSession(true).setAttribute(AccessServiceImpl.SESSION_ACTIVE_SITE_ID, SITE_A);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        assertThat(access.can("objects:pedido:read")).isTrue();

        request.getSession().setAttribute(AccessServiceImpl.SESSION_ACTIVE_SITE_ID, SITE_B);
        assertThat(access.can("objects:pedido:read")).isFalse();
    }

    @Test
    void siteGrantsAreCachedUntilAccessChanges() {
        loginWith("ROLE_VIEWER");
        siteRole(SITE_A, permission("objects:pedido:read", true));

        access.can("objects:pedido:read", SITE_A);
        access.can("objects:pedido:read", SITE_B);
        verify(userSiteRoleRepository, times(1)).findByUserIdAndInstanceIdWithPermissions(user.getId(), INSTANCE);

        access.onAccessChanged(new AccessChangedEvent(INSTANCE, UUID.randomUUID())); // otro usuario
        access.can("objects:pedido:read", SITE_A);
        verify(userSiteRoleRepository, times(1)).findByUserIdAndInstanceIdWithPermissions(user.getId(), INSTANCE);

        access.onAccessChanged(new AccessChangedEvent(INSTANCE, user.getId()));
        access.can("objects:pedido:read", SITE_A);
        verify(userSiteRoleRepository, times(2)).findByUserIdAndInstanceIdWithPermissions(user.getId(), INSTANCE);

        access.onAccessChanged(new AccessChangedEvent(null, null)); // cambió un rol
        access.can("objects:pedido:read", SITE_A);
        verify(userSiteRoleRepository, times(3)).findByUserIdAndInstanceIdWithPermissions(user.getId(), INSTANCE);
    }

    @Test
    void blankPermissionIsAlwaysDenied() {
        loginWith("ROLE_SUPER_ADMIN");
        assertThat(access.can(" ", SITE_A)).isFalse();
        assertThat(access.can(null)).isFalse();
        assertThat(access.sitesWhere("")).isEmpty();
    }
}
