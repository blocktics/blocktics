package io.blocktics.auth.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RoleNameTest {

    @Test
    void canonicalNameStripsAuthorityPrefixAndUppercases() {
        assertThat(Role.canonicalName("ROLE_SUPER_ADMIN")).isEqualTo("SUPER_ADMIN");
        assertThat(Role.canonicalName(" role_editor ")).isEqualTo("EDITOR");
        assertThat(Role.canonicalName("viewer")).isEqualTo("VIEWER");
        assertThat(Role.canonicalName(null)).isNull();
    }

    @Test
    void detectsSuperAdminWithOrWithoutPrefix() {
        assertThat(Role.isSuperAdminName("SUPER_ADMIN")).isTrue();
        assertThat(Role.isSuperAdminName("ROLE_SUPER_ADMIN")).isTrue();
        assertThat(Role.isSuperAdminName("ADMIN")).isFalse();
        assertThat(Role.isSuperAdminName(null)).isFalse();
    }

    @Test
    void detectsAllPredefinedRolesAsSystemRoles() {
        for (Role.PredefinedRoles r : Role.PredefinedRoles.values()) {
            assertThat(Role.isSystemRoleName(r.name())).as(r.name()).isTrue();
            assertThat(Role.isSystemRoleName("ROLE_" + r.name())).as(r.name()).isTrue();
        }
        assertThat(Role.isSystemRoleName("REVISOR")).isFalse();
    }
}
