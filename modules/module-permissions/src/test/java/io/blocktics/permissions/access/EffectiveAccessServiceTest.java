package io.blocktics.permissions.access;

import io.blocktics.auth.domain.Permission;
import io.blocktics.auth.domain.Role;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.domain.UserSiteRole;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.repository.UserSiteRoleRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.TenantContext;
import io.blocktics.platform.security.EffectiveAccessQuery.Grant;
import io.blocktics.platform.security.EffectiveAccessQuery.Summary;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EffectiveAccessServiceTest {

    private final UUID instance = UUID.randomUUID();
    private final UUID kiosco = UUID.randomUUID();
    private final UUID libreria = UUID.randomUUID();
    private final UserRepository users = mock(UserRepository.class);
    private final UserSiteRoleRepository siteRoles = mock(UserSiteRoleRepository.class);
    private final PlatformAPI platformAPI = mock(PlatformAPI.class);
    private final EffectiveAccessService service = new EffectiveAccessService(users, siteRoles, platformAPI);

    @Test
    void sumsGlobalAndSiteRolesWithTheSameRulesAsAccessService() {
        when(platformAPI.currentTenant()).thenReturn(new TenantContext(instance, null, null));
        Permission read = perm("objects:pedido:read", "INSTANCE,SITE", "Ver pedidos");
        Permission update = perm("objects:pedido:update", "INSTANCE,SITE", "Editar pedidos");
        Permission sites = perm("cms:sites:manage", "INSTANCE", "Crear y configurar sitios");
        Role reports = role("REPORTES", Role.RoleScope.GLOBAL, read);
        Role store = role("ENCARGADO", Role.RoleScope.SITE, read, update, sites);
        User u = new User();
        u.setId(UUID.randomUUID());
        u.setRoles(List.of(reports));
        when(users.findByIdAndInstanceId(u.getId(), instance)).thenReturn(Optional.of(u));
        when(siteRoles.findByUserIdAndInstanceIdWithPermissions(u.getId(), instance)).thenReturn(List.of(
            new UserSiteRole(instance, u.getId(), kiosco, store), new UserSiteRole(instance, u.getId(), libreria, store)));

        Summary s = service.forUser(u.getId());

        assertThat(s.fullAccess()).isFalse();
        assertThat(s.grants()).extracting(Grant::permission).containsExactly("objects:pedido:update", "objects:pedido:read");
        Grant readGrant = s.grants().get(1);
        assertThat(readGrant.global()).isTrue();
        assertThat(readGrant.siteIds()).isEmpty();
        assertThat(readGrant.roles()).containsExactly("REPORTES", "ENCARGADO");
        Grant updateGrant = s.grants().get(0);
        assertThat(updateGrant.global()).isFalse();
        assertThat(updateGrant.siteIds()).containsExactlyInAnyOrder(kiosco, libreria);
        // cms:sites:manage no tiene alcance SITE: un rol de sitio no lo da
    }

    @Test
    void adminHasFullAccessAndUnknownUsersNothing() {
        when(platformAPI.currentTenant()).thenReturn(new TenantContext(instance, null, null));
        User u = new User();
        u.setId(UUID.randomUUID());
        u.setRoles(List.of(role("ADMIN", Role.RoleScope.GLOBAL)));
        when(users.findByIdAndInstanceId(u.getId(), instance)).thenReturn(Optional.of(u));
        assertThat(service.forUser(u.getId()).fullAccessRole()).isEqualTo("ADMIN");
        assertThat(service.forUser(UUID.randomUUID()).grants()).isEmpty();
    }

    @Test
    void profileShowsNameAndRoleLabelsForTheSite() {
        Permission read = perm("objects:pedido:read", "INSTANCE,SITE", "Ver pedidos");
        Role guest = role("GUEST", Role.RoleScope.GLOBAL);
        Role store = role("ENCARGADO_TIENDA", Role.RoleScope.SITE, read);
        store.setDescription("Encargado de tienda");
        Role other = role("CAJERO", Role.RoleScope.SITE, read);
        io.blocktics.auth.domain.Instance inst = new io.blocktics.auth.domain.Instance();
        inst.setId(instance);
        User u = new User();
        u.setId(UUID.randomUUID());
        u.setUsername("ana.k");
        u.setFirstName("Ana");
        u.setLastName("Pérez");
        u.setInstance(inst);
        u.setRoles(List.of(guest));
        when(users.findById(u.getId())).thenReturn(Optional.of(u));
        when(siteRoles.findByUserIdAndInstanceIdWithPermissions(u.getId(), instance)).thenReturn(List.of(
            new UserSiteRole(instance, u.getId(), kiosco, store), new UserSiteRole(instance, u.getId(), libreria, other)));

        var p = service.profile(u.getId(), kiosco);

        assertThat(p.displayName()).isEqualTo("Ana Pérez");
        // GUEST no tiene permisos: no se muestra; CAJERO es de otro sitio
        assertThat(p.roleLabels()).containsExactly("Encargado de tienda");
        u.setFirstName(null);
        u.setLastName(null);
        assertThat(service.profile(u.getId(), null).displayName()).isEqualTo("ana.k");
        assertThat(service.profile(UUID.randomUUID(), null).displayName()).isNull();
    }

    private static Role role(String name, Role.RoleScope scope, Permission... perms) {
        Role r = new Role();
        r.setId(UUID.randomUUID());
        r.setName(name);
        r.setScope(scope);
        r.setPermissions(List.of(perms));
        return r;
    }

    private static Permission perm(String name, String scopes, String label) {
        Permission p = new Permission();
        p.setId(UUID.randomUUID());
        p.setName(name);
        p.setScopes(scopes);
        p.setLabel(label);
        p.setGroupName("Pedidos");
        return p;
    }
}
