package io.blocktics.auth.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.AuthorityUtils;

import static org.assertj.core.api.Assertions.assertThat;

class PanelAccessTest {

    @Test
    void staffRolesEnter() {
        assertThat(PanelAccess.canEnter(AuthorityUtils.createAuthorityList("ROLE_VIEWER"))).isTrue();
        assertThat(PanelAccess.canEnter(AuthorityUtils.createAuthorityList("ROLE_ADMIN"))).isTrue();
    }

    @Test
    void anyGlobalPermissionEnters() {
        assertThat(PanelAccess.canEnter(AuthorityUtils.createAuthorityList("ROLE_GERENCIA", "objects:pedido:read"))).isTrue();
    }

    @Test
    void customRoleWithoutPermissionsOrAnonymousStayOut() {
        assertThat(PanelAccess.canEnter(AuthorityUtils.createAuthorityList("ROLE_GERENCIA", "INSTANCE_x"))).isFalse();
        assertThat(PanelAccess.canEnter(AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"))).isFalse();
        assertThat(PanelAccess.canEnter(null)).isFalse();
    }
}
