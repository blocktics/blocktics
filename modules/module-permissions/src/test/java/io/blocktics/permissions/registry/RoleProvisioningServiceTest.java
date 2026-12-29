package io.blocktics.permissions.registry;

import io.blocktics.auth.domain.Permission;
import io.blocktics.auth.domain.Role;
import io.blocktics.auth.repository.PermissionRepository;
import io.blocktics.auth.repository.RoleRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.security.RoleProvisioningAPI.Result;
import io.blocktics.platform.security.RoleProvisioningAPI.RoleSpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** {@code roles.json} (ADR-0057 §8). */
class RoleProvisioningServiceTest {

    private final UUID instance = UUID.randomUUID();
    private final RoleRepository roles = mock(RoleRepository.class);
    private final PermissionRepository permissions = mock(PermissionRepository.class);
    private final PermissionRegistry registry = mock(PermissionRegistry.class);
    private RoleProvisioningService service;

    @BeforeEach
    void setUp() {
        service = new RoleProvisioningService(roles, permissions, registry, mock(PlatformAPI.class));
        when(permissions.findVisible(instance)).thenReturn(List.of(
            perm("objects:pedido:read", "INSTANCE,SITE"), perm("objects:pedido:update", "INSTANCE,SITE"),
            perm("objects:producto:read", "INSTANCE,SITE"), perm("dashboards:resumen-marcas:view", "INSTANCE"),
            perm("instance:delete", "INSTANCE"), perm("cms:sites:manage", "INSTANCE")));
        when(roles.findVisibleByName(any(), any())).thenReturn(Optional.empty());
        when(roles.save(any(Role.class))).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void createsASiteRoleWithWildcardsAndOnlySiteScopedPermissions() {
        Result r = service.ensureRole(instance, new RoleSpec("encargado_tienda", "Encargado de tienda", "site", null,
            List.of("objects:pedido:*", "dashboards:resumen-marcas:view", "no:existe:read")));

        ArgumentCaptor<Role> saved = ArgumentCaptor.forClass(Role.class);
        verify(roles).save(saved.capture());
        Role role = saved.getValue();
        assertThat(role.getName()).isEqualTo("ENCARGADO_TIENDA");
        assertThat(role.isSiteRole()).isTrue();
        assertThat(role.getDescription()).isEqualTo("Encargado de tienda");
        assertThat(role.getLevel()).isEqualTo(RoleProvisioningService.DEFAULT_LEVEL);
        assertThat(role.getInstanceId()).isEqualTo(instance);
        assertThat(role.getPermissions()).extracting(Permission::getName)
            .containsExactlyInAnyOrder("objects:pedido:read", "objects:pedido:update");
        assertThat(r.created()).isTrue();
        assertThat(r.skipped()).containsExactly("dashboards:resumen-marcas:view", "no:existe:read");
        verify(registry).syncDeclared();
        verify(registry).syncDynamic(instance);
    }

    @Test
    void anExistingRoleOnlyGainsPermissions() {
        Permission kept = perm("cms:sites:manage", "INSTANCE");
        Role existing = new Role();
        existing.setName("GERENCIA");
        existing.setInstanceId(instance);
        existing.setDescription("Gerencia");
        existing.setPermissions(new ArrayList<>(List.of(kept)));
        when(roles.findVisibleByName("GERENCIA", instance)).thenReturn(Optional.of(existing));

        Result r = service.ensureRole(instance, new RoleSpec("GERENCIA", "Otra etiqueta", "global", 99,
            List.of("objects:pedido:read", "instance:delete")));

        assertThat(r.created()).isFalse();
        assertThat(r.permissionsAdded()).isEqualTo(1);
        assertThat(existing.getPermissions()).extracting(Permission::getName)
            .containsExactlyInAnyOrder("cms:sites:manage", "objects:pedido:read");
        assertThat(existing.getDescription()).isEqualTo("Gerencia");
        assertThat(r.skipped()).containsExactly("instance:delete");
    }

    @Test
    void permissionsFromDiskPluginsAreGrantedOncePluginsAreLoaded() {
        when(roles.save(any(Role.class))).thenAnswer(i -> {
            Role saved = i.getArgument(0);
            when(roles.findVisibleByName(saved.getName(), instance)).thenReturn(Optional.of(saved));
            return saved;
        });
        service.ensureRole(instance, new RoleSpec("FRONT_DESK", "Recepción", "site", 30,
            List.of("objects:pedido:read", "hotel:booking:*", "instance:delete", "no:existe:read")));

        when(permissions.findVisible(instance)).thenReturn(List.of(
            perm("objects:pedido:update", "INSTANCE,SITE"), perm("instance:delete", "INSTANCE"),
            perm("hotel:booking:view", "INSTANCE,SITE"), perm("hotel:booking:checkin", "INSTANCE,SITE")));
        service.grantPermissionsFromPlugins();
        service.grantPermissionsFromPlugins();

        assertThat(roles.findVisibleByName("FRONT_DESK", instance).orElseThrow().getPermissions())
            .extracting(Permission::getName)
            .containsExactlyInAnyOrder("objects:pedido:read", "hotel:booking:view", "hotel:booking:checkin");
    }

    @Test
    void aRoleDeletedBeforePluginsLoadIsNotCreatedAgain() {
        service.ensureRole(instance, new RoleSpec("FRONT_DESK", "Recepción", "site", 30, List.of("hotel:booking:*")));
        verify(roles).save(any());

        service.grantPermissionsFromPlugins();

        verify(roles).save(any());
    }

    @Test
    void systemRolesAndBadNamesAreRefused() {
        assertThatThrownBy(() -> service.ensureRole(instance, new RoleSpec("admin", null, "global", null, List.of())))
            .hasMessageContaining("rol del sistema");
        assertThatThrownBy(() -> service.ensureRole(instance, new RoleSpec("con espacio", null, "global", null, List.of())))
            .hasMessageContaining("inválido");
        verify(roles, never()).save(any());
    }

    @Test
    void levelIsCappedBelowAdmin() {
        service.ensureRole(instance, new RoleSpec("GERENCIA", "Gerencia", "global", 95, List.of("objects:pedido:read")));
        ArgumentCaptor<Role> saved = ArgumentCaptor.forClass(Role.class);
        verify(roles).save(saved.capture());
        assertThat(saved.getValue().getLevel()).isEqualTo(RoleProvisioningService.MAX_LEVEL);
    }

    private static Permission perm(String name, String scopes) {
        Permission p = new Permission();
        p.setId(UUID.randomUUID());
        p.setName(name);
        p.setScopes(scopes);
        return p;
    }
}
