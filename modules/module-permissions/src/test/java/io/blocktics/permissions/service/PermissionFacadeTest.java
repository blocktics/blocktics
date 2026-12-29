package io.blocktics.permissions.service;

import io.blocktics.auth.domain.Permission;
import io.blocktics.auth.domain.Role;
import io.blocktics.auth.repository.PermissionRepository;
import io.blocktics.auth.repository.RoleRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.TenantContext;
import io.blocktics.platform.api.UserContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PermissionFacadeTest {

    @Mock private RoleRepository roleRepository;
    @Mock private PermissionRepository permissionRepository;
    @Mock private PlatformAPI platformAPI;

    private static final UUID INSTANCE = UUID.randomUUID();
    private static final UUID OTHER_INSTANCE = UUID.randomUUID();

    private PermissionFacade facade;

    @BeforeEach
    void setUp() {
        facade = new PermissionFacade(roleRepository, permissionRepository, platformAPI);
        lenient().when(platformAPI.currentTenant()).thenReturn(new TenantContext(INSTANCE, "localhost", null));
        actAs("ROLE_SUPER_ADMIN"); // por defecto; los tests de ADMIN lo sobrescriben
    }

    private void actAs(String... authorities) {
        lenient().when(platformAPI.currentUser()).thenReturn(new UserContext(
            UUID.randomUUID(), "actor", "actor@test.com", Set.of(authorities), INSTANCE, null));
    }

    /** Actor ADMIN (nivel 80) cuyo rol tiene solo los permisos indicados. */
    private void actAsAdminWith(Permission... own) {
        actAs("ADMIN"); // formato real de PlatformAPIImpl: nombre de rol sin prefijo
        Role admin = role("ADMIN", 80);
        admin.setPermissions(List.of(own));
        lenient().when(roleRepository.findVisibleByName("ADMIN", INSTANCE)).thenReturn(Optional.of(admin));
    }

    // ── ADMIN (no SUPER_ADMIN) ────────────────────────────────────────────────

    @Test
    void adminCanCreateCustomRoleBelowOwnLevelWithOwnPermissions() {
        Permission own = permission();
        actAsAdminWith(own);
        when(roleRepository.existsVisibleByName("REVISOR", INSTANCE)).thenReturn(false);
        when(permissionRepository.findAllById(List.of(own.getId()))).thenReturn(List.of(own));
        when(roleRepository.save(any(Role.class))).thenAnswer(inv -> inv.getArgument(0));

        Role created = facade.createRole("REVISOR", null, 50, List.of(own.getId()));

        assertThat(created.getLevel()).isEqualTo(50);
        assertThat(created.getPermissions()).containsExactly(own);
    }

    @ParameterizedTest
    @ValueSource(ints = {80, 90, 99})
    void adminCannotCreateRoleAtOrAboveOwnLevel(int level) {
        actAsAdminWith();
        when(roleRepository.existsVisibleByName("REVISOR", INSTANCE)).thenReturn(false);

        assertThatThrownBy(() -> facade.createRole("REVISOR", null, level, null))
            .isInstanceOf(RoleValidationException.class)
            .hasMessageContaining("entre 1 y 79");
        verify(roleRepository, never()).save(any());
    }

    @Test
    void adminCannotGrantPermissionItDoesNotHave() {
        actAsAdminWith(permission());
        UUID systemAdminPerm = UUID.randomUUID();
        when(roleRepository.existsVisibleByName("REVISOR", INSTANCE)).thenReturn(false);

        assertThatThrownBy(() -> facade.createRole("REVISOR", null, 30, List.of(systemAdminPerm)))
            .isInstanceOf(RoleValidationException.class)
            .hasMessageContaining("no tiene");
        verify(roleRepository, never()).save(any());
    }

    @Test
    void adminCannotEditSystemRoles() {
        actAsAdminWith();
        for (String name : List.of("ADMIN", "EDITOR", "VIEWER", "GUEST")) {
            Role r = role(name, 10);
            when(roleRepository.findByIdWithPermissions(r.getId())).thenReturn(Optional.of(r));

            assertThatThrownBy(() -> facade.updateRole(r.getId(), "x", null, List.of()))
                .as(name)
                .isInstanceOf(RoleValidationException.class)
                .hasMessageContaining("SUPER_ADMIN");
        }
        verify(roleRepository, never()).save(any());
    }

    @Test
    void adminCannotEditOrDeleteCustomRoleAtOrAboveOwnLevel() {
        actAsAdminWith();
        Role high = role("AUDITOR", 85);
        when(roleRepository.findByIdWithPermissions(high.getId())).thenReturn(Optional.of(high));
        when(roleRepository.findById(high.getId())).thenReturn(Optional.of(high));

        assertThatThrownBy(() -> facade.updateRole(high.getId(), "x", 10, List.of()))
            .isInstanceOf(RoleValidationException.class);
        assertThatThrownBy(() -> facade.deleteRole(high.getId()))
            .isInstanceOf(RoleValidationException.class);
        verify(roleRepository, never()).save(any());
        verify(roleRepository, never()).delete(any());
    }

    @Test
    void adminUpdateKeepsPermissionsItCannotGrant() {
        Permission own = permission();
        Permission foreign = permission();
        actAsAdminWith(own);
        Role custom = role("REVISOR", 30);
        custom.setPermissions(List.of(foreign));
        when(roleRepository.findByIdWithPermissions(custom.getId())).thenReturn(Optional.of(custom));
        when(permissionRepository.findAllById(List.of(own.getId()))).thenReturn(List.of(own));
        when(roleRepository.save(any(Role.class))).thenAnswer(inv -> inv.getArgument(0));

        Role updated = facade.updateRole(custom.getId(), "x", 40, List.of(own.getId()));

        assertThat(updated.getPermissions()).containsExactlyInAnyOrder(own, foreign);
        assertThat(updated.getLevel()).isEqualTo(40);
    }

    @Test
    void adminCanDeleteCustomRoleBelowOwnLevel() {
        actAsAdminWith();
        Role custom = role("REVISOR", 30);
        when(roleRepository.findById(custom.getId())).thenReturn(Optional.of(custom));

        facade.deleteRole(custom.getId());

        verify(roleRepository).delete(custom);
    }

    @Test
    void accessReflectsActorLevelAndPermissions() {
        Permission own = permission();
        actAsAdminWith(own);

        RoleAccess access = facade.currentAccess();

        assertThat(access.isSuperAdmin()).isFalse();
        assertThat(access.getLevel()).isEqualTo(80);
        assertThat(access.getMaxLevel()).isEqualTo(79);
        assertThat(access.canGrant(own)).isTrue();
        assertThat(access.canGrant(permission())).isFalse();
        assertThat(access.canEdit(role("EDITOR", 40))).isFalse();
        assertThat(access.canEdit(role("REVISOR", 30))).isTrue();
    }

    @Test
    void accessAcceptsAuthorityPrefixedRoleNames() {
        actAs("ROLE_ADMIN", "INSTANCE_" + UUID.randomUUID());
        lenient().when(roleRepository.findVisibleByName("ADMIN", INSTANCE)).thenReturn(Optional.of(role("ADMIN", 80)));

        assertThat(facade.currentAccess().getLevel()).isEqualTo(80);
    }

    // ── Aislamiento por instancia ─────────────────────────────────────────────

    @Test
    void createdRoleBelongsToCurrentInstance() {
        when(roleRepository.existsVisibleByName("REVISOR", INSTANCE)).thenReturn(false);
        when(roleRepository.save(any(Role.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThat(facade.createRole("REVISOR", null, null, null).getInstanceId()).isEqualTo(INSTANCE);
    }

    @Test
    void cannotCreateRoleWithNameOfGlobalRole() {
        when(roleRepository.existsVisibleByName("EDITOR", INSTANCE)).thenReturn(true);

        assertThatThrownBy(() -> facade.createRole("EDITOR", null, null, null))
            .isInstanceOf(RoleValidationException.class)
            .hasMessageContaining("Ya existe");
    }

    @Test
    void roleFromAnotherInstanceIsInvisible() {
        Role foreign = role("REVISOR", 10, OTHER_INSTANCE);
        when(roleRepository.findByIdWithPermissions(foreign.getId())).thenReturn(Optional.of(foreign));
        when(roleRepository.findById(foreign.getId())).thenReturn(Optional.of(foreign));

        assertThat(facade.findRoleById(foreign.getId())).isEmpty();
        assertThatThrownBy(() -> facade.updateRole(foreign.getId(), "x", 10, List.of()))
            .isInstanceOf(RoleValidationException.class).hasMessageContaining("no encontrado");
        assertThatThrownBy(() -> facade.deleteRole(foreign.getId()))
            .isInstanceOf(RoleValidationException.class).hasMessageContaining("no encontrado");
        verify(roleRepository, never()).save(any());
        verify(roleRepository, never()).delete(any());
    }

    @Test
    void adminCannotEditOrDeleteGlobalCustomRole() {
        actAsAdminWith();
        Role global = role("LEGACY", 10, null);

        RoleAccess access = facade.currentAccess();

        assertThat(access.canEdit(global)).isFalse();
        assertThat(access.canDelete(global)).isFalse();
    }

    @Test
    void failsWithoutActiveInstance() {
        when(platformAPI.currentTenant()).thenReturn(new TenantContext(null, null, null));

        assertThatThrownBy(() -> facade.createRole("REVISOR", null, null, null))
            .isInstanceOf(RoleValidationException.class)
            .hasMessageContaining("instancia");
    }

    @Test
    void userWithoutSessionCannotDoAnything() {
        when(platformAPI.currentUser()).thenReturn(null);

        RoleAccess access = facade.currentAccess();

        assertThat(access.canCreate()).isFalse();
        assertThat(access.canEdit(role("REVISOR", 1))).isFalse();
        assertThat(access.canDelete(role("REVISOR", 1))).isFalse();
    }

    // ── create ────────────────────────────────────────────────────────────────

    @Test
    void createRoleSetsDefaultsForNotNullColumns() {
        when(roleRepository.existsVisibleByName("REVISOR", INSTANCE)).thenReturn(false);
        when(roleRepository.save(any(Role.class))).thenAnswer(inv -> inv.getArgument(0));

        Role created = facade.createRole(" revisor ", null, null, null);

        assertThat(created.getName()).isEqualTo("REVISOR");
        assertThat(created.getDescription()).isEqualTo("");
        assertThat(created.getLevel()).isEqualTo(PermissionFacade.DEFAULT_CUSTOM_LEVEL);
        assertThat(created.getPermissions()).isEmpty();
    }

    @Test
    void createRoleStripsAuthorityPrefix() {
        when(roleRepository.existsVisibleByName("PUBLICADOR", INSTANCE)).thenReturn(false);
        when(roleRepository.save(any(Role.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThat(facade.createRole("ROLE_PUBLICADOR", "x", 30, List.of()).getName()).isEqualTo("PUBLICADOR");
    }

    @Test
    void createRoleAssignsSelectedPermissions() {
        Permission p = permission();
        when(roleRepository.existsVisibleByName("REVISOR", INSTANCE)).thenReturn(false);
        when(permissionRepository.findAllById(List.of(p.getId()))).thenReturn(List.of(p));
        when(roleRepository.save(any(Role.class))).thenAnswer(inv -> inv.getArgument(0));

        Role created = facade.createRole("REVISOR", "Revisa", 30, List.of(p.getId(), p.getId()));

        assertThat(created.getPermissions()).containsExactly(p);
    }

    @Test
    void createRoleRejectsDuplicateName() {
        when(roleRepository.existsVisibleByName("EDITOR", INSTANCE)).thenReturn(true);

        assertThatThrownBy(() -> facade.createRole("editor", null, null, null))
            .isInstanceOf(RoleValidationException.class)
            .hasMessageContaining("Ya existe");
        verify(roleRepository, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "A", "1ROL", "ROL-X", "ROL X", "ÑANDU"})
    void createRoleRejectsInvalidNames(String name) {
        assertThatThrownBy(() -> facade.createRole(name, null, null, null))
            .isInstanceOf(RoleValidationException.class);
        verify(roleRepository, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, 100, 500})
    void createRoleRejectsLevelOutOfRange(int level) {
        when(roleRepository.existsVisibleByName("REVISOR", INSTANCE)).thenReturn(false);

        assertThatThrownBy(() -> facade.createRole("REVISOR", null, level, null))
            .isInstanceOf(RoleValidationException.class)
            .hasMessageContaining("nivel");
    }

    @Test
    void createRoleRejectsUnknownPermissionIds() {
        UUID unknown = UUID.randomUUID();
        when(roleRepository.existsVisibleByName("REVISOR", INSTANCE)).thenReturn(false);
        when(permissionRepository.findAllById(List.of(unknown))).thenReturn(List.of());

        assertThatThrownBy(() -> facade.createRole("REVISOR", null, null, List.of(unknown)))
            .isInstanceOf(RoleValidationException.class);
    }

    // ── update ────────────────────────────────────────────────────────────────

    @Test
    void updateRoleRejectsSuperAdmin() {
        Role sa = role("SUPER_ADMIN", 100);
        when(roleRepository.findByIdWithPermissions(sa.getId())).thenReturn(Optional.of(sa));

        assertThatThrownBy(() -> facade.updateRole(sa.getId(), "x", null, List.of()))
            .isInstanceOf(RoleValidationException.class);
        verify(roleRepository, never()).save(any());
    }

    @Test
    void updateSystemRoleChangesPermissionsButNotLevel() {
        Role editor = role("EDITOR", 40);
        Permission p = permission();
        when(roleRepository.findByIdWithPermissions(editor.getId())).thenReturn(Optional.of(editor));
        when(permissionRepository.findAllById(List.of(p.getId()))).thenReturn(List.of(p));
        when(roleRepository.save(any(Role.class))).thenAnswer(inv -> inv.getArgument(0));

        Role updated = facade.updateRole(editor.getId(), "Editor", 5, List.of(p.getId()));

        assertThat(updated.getLevel()).isEqualTo(40);
        assertThat(updated.getPermissions()).containsExactly(p);
    }

    @Test
    void updateCustomRoleChangesLevel() {
        Role custom = role("REVISOR", 10);
        when(roleRepository.findByIdWithPermissions(custom.getId())).thenReturn(Optional.of(custom));
        when(roleRepository.save(any(Role.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThat(facade.updateRole(custom.getId(), null, 35, null).getLevel()).isEqualTo(35);
    }

    // ── delete ────────────────────────────────────────────────────────────────

    @Test
    void deleteRoleRejectsEveryPredefinedRole() {
        for (Role.PredefinedRoles predefined : Role.PredefinedRoles.values()) {
            Role r = role(predefined.name(), predefined.getLevel());
            when(roleRepository.findById(r.getId())).thenReturn(Optional.of(r));

            assertThatThrownBy(() -> facade.deleteRole(r.getId()))
                .as(predefined.name())
                .isInstanceOf(RoleValidationException.class)
                .hasMessageContaining("roles del sistema");
        }
        verify(roleRepository, never()).delete(any());
    }

    @Test
    void deleteRoleRemovesCustomRole() {
        Role custom = role("REVISOR", 10);
        when(roleRepository.findById(custom.getId())).thenReturn(Optional.of(custom));

        facade.deleteRole(custom.getId());

        ArgumentCaptor<Role> captor = ArgumentCaptor.forClass(Role.class);
        verify(roleRepository).delete(captor.capture());
        assertThat(captor.getValue().getName()).isEqualTo("REVISOR");
    }

    @Test
    void deleteRoleFailsWhenNotFound() {
        UUID id = UUID.randomUUID();
        when(roleRepository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> facade.deleteRole(id))
            .isInstanceOf(RoleValidationException.class)
            .hasMessageContaining("no encontrado");
    }

    @Test
    void findAllRolesLoadsPermissionsEagerly() {
        facade.findAllRoles();

        verify(roleRepository).findVisibleWithPermissions(INSTANCE);
        verify(roleRepository, never()).findAll();
    }

    /** Roles del sistema: globales. Personalizados: de la instancia actual. */
    private static Role role(String name, int level) {
        return role(name, level, Role.isSystemRoleName(name) ? null : INSTANCE);
    }

    private static Role role(String name, int level, UUID instanceId) {
        Role r = new Role();
        r.setId(UUID.randomUUID());
        r.setName(name);
        r.setInstanceId(instanceId);
        r.setDescription("");
        r.setLevel(level);
        return r;
    }

    private static Permission permission() {
        Permission p = new Permission();
        p.setId(UUID.randomUUID());
        p.setName("content:read");
        p.setResource("content");
        p.setAction("read");
        return p;
    }
}
