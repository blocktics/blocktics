package io.blocktics.users.service;

import io.blocktics.auth.domain.Permission;
import io.blocktics.auth.domain.Role;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.domain.UserSiteRole;
import io.blocktics.auth.repository.InstanceRepository;
import io.blocktics.auth.repository.RoleRepository;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.repository.UserSiteRoleRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.TenantContext;
import io.blocktics.platform.api.UserContext;
import io.blocktics.platform.security.AccessService;
import io.blocktics.users.dto.UserDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** ADR-0057 fase 4: quien gestiona usuarios sin ser ADMIN no puede dar más de lo que tiene. */
class UserManagementEscalationTest {

    private final UUID tenant = UUID.randomUUID();
    private final UUID kiosco = UUID.randomUUID();
    private final UserRepository users = mock(UserRepository.class);
    private final RoleRepository roles = mock(RoleRepository.class);
    private final UserSiteRoleRepository siteRoles = mock(UserSiteRoleRepository.class);
    private final InstanceRepository instances = mock(InstanceRepository.class);
    private final PlatformAPI platformAPI = mock(PlatformAPI.class);
    private final AccessService access = mock(AccessService.class);
    private UserManagementService service;

    private Role admin, encargado, gerencia;

    @BeforeEach
    void setUp() {
        when(platformAPI.currentTenant()).thenReturn(new TenantContext(tenant, null, null));
        service = new UserManagementService(users, roles, siteRoles, mock(PasswordEncoder.class), instances, platformAPI,
            mock(io.blocktics.auth.passkey.PasskeyService.class),
            mock(io.blocktics.auth.service.PersonalApiTokenService.class),
            mock(io.blocktics.auth.service.SessionManagementService.class));
        service.setAccess(access);
        admin = role("ADMIN", Role.RoleScope.GLOBAL);
        encargado = role("ENCARGADO_TIENDA", Role.RoleScope.SITE, perm("objects:pedido:read"), perm("objects:pedido:update"));
        gerencia = role("GERENCIA", Role.RoleScope.GLOBAL, perm("objects:pedido:read"), perm("user:update"));
        when(roles.findVisible(tenant)).thenReturn(List.of(admin, gerencia));
        when(roles.findVisibleByScope(tenant, Role.RoleScope.SITE)).thenReturn(List.of(encargado));
        when(roles.findVisibleByName("ADMIN", tenant)).thenReturn(Optional.of(admin));
        when(roles.findVisibleByName("GERENCIA", tenant)).thenReturn(Optional.of(gerencia));
        when(roles.findById(encargado.getId())).thenReturn(Optional.of(encargado));
        when(platformAPI.currentUser()).thenReturn(new UserContext(UUID.randomUUID(), "g", "g@x.test", Set.of("GERENCIA"), tenant, null));
    }

    @Test
    void aManagerOnlySeesRolesItCouldGrant() {
        when(access.can("objects:pedido:read", null)).thenReturn(true);
        when(access.can("user:update", null)).thenReturn(true);
        assertThat(service.findAssignableRoles()).containsExactly(gerencia);

        when(access.sitesWhere("objects:pedido:read")).thenReturn(Set.of(kiosco));
        when(access.sitesWhere("objects:pedido:update")).thenReturn(Set.of());
        assertThat(service.findAssignableSiteRoles()).isEmpty();
    }

    @Test
    void aManagerCannotMakeSomeoneAdmin() {
        UserDto dto = new UserDto();
        dto.setUsername("nuevo");
        dto.setEmail("n@x.test");
        dto.setNewPassword("Secreta123!");
        dto.setRoleNames(List.of("ADMIN"));
        assertThatThrownBy(() -> service.create(dto)).hasMessageContaining("No puede asignar el rol ADMIN");
        verify(users, never()).save(any());
    }

    @Test
    void aManagerCannotTouchAnAdmin() {
        User target = user(admin);
        assertThatThrownBy(() -> service.changeStatus(target.getId(), User.UserStatus.INACTIVE))
            .hasMessageContaining("No puede modificar a este usuario");
        assertThatThrownBy(() -> service.delete(target.getId())).hasMessageContaining("No puede modificar a este usuario");
    }

    @Test
    void siteRolesAreGrantedOnlyWhereTheManagerHasEveryPermission() {
        User target = user();
        when(access.can("objects:pedido:read", kiosco)).thenReturn(true);
        assertThatThrownBy(() -> service.assignSiteRole(target.getId(), kiosco, encargado.getId()))
            .hasMessageContaining("en ese sitio");

        when(access.can("objects:pedido:update", kiosco)).thenReturn(true);
        when(siteRoles.save(any(UserSiteRole.class))).thenAnswer(i -> i.getArgument(0));
        assertThat(service.assignSiteRole(target.getId(), kiosco, encargado.getId())).isNotNull();
    }

    @Test
    void adminsKeepTheUsualRules() {
        when(platformAPI.currentUser()).thenReturn(new UserContext(UUID.randomUUID(), "a", "a@x.test", Set.of("ADMIN"), tenant, null));
        assertThat(service.findAssignableRoles()).containsExactly(admin, gerencia);
        assertThat(service.canGrant(encargado, kiosco)).isTrue();
    }

    private User user(Role... globalRoles) {
        User u = new User();
        u.setId(UUID.randomUUID());
        u.setRoles(List.of(globalRoles));
        when(users.findByIdAndInstanceId(u.getId(), tenant)).thenReturn(Optional.of(u));
        return u;
    }

    private static Role role(String name, Role.RoleScope scope, Permission... perms) {
        Role r = new Role();
        r.setId(UUID.randomUUID());
        r.setName(name);
        r.setScope(scope);
        r.setPermissions(List.of(perms));
        return r;
    }

    private static Permission perm(String name) {
        Permission p = new Permission();
        p.setId(UUID.randomUUID());
        p.setName(name);
        p.setScopes("INSTANCE,SITE");
        return p;
    }
}
