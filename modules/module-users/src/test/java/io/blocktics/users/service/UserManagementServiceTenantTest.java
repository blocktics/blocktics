package io.blocktics.users.service;

import io.blocktics.auth.repository.InstanceRepository;
import io.blocktics.auth.repository.RoleRepository;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import io.blocktics.auth.domain.Role;
import io.blocktics.auth.domain.User;
import io.blocktics.platform.api.UserContext;
import io.blocktics.users.dto.UserDto;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserManagementServiceTenantTest {

    private final UUID tenantA = UUID.randomUUID();
    private final UUID tenantB = UUID.randomUUID();

    @Mock private UserRepository userRepository;
    @Mock private RoleRepository roleRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private InstanceRepository instanceRepository;
    @Mock private PlatformAPI platformAPI;

    private UserManagementService service;

    @BeforeEach
    void setUp() {
        lenient().when(platformAPI.currentTenant()).thenReturn(new TenantContext(tenantA, null, null));
        service = new UserManagementService(userRepository, roleRepository, passwordEncoder,
            instanceRepository, platformAPI, org.mockito.Mockito.mock(io.blocktics.auth.passkey.PasskeyService.class),
            org.mockito.Mockito.mock(io.blocktics.auth.service.PersonalApiTokenService.class),
            org.mockito.Mockito.mock(io.blocktics.auth.service.SessionManagementService.class));
    }

    @Test
    void shouldRejectRequestedTenantDifferentFromAuthenticatedTenant() {
        assertThatThrownBy(() -> service.findByInstance(tenantB))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("no coincide");
        verifyNoInteractions(userRepository);
    }

    @Test
    void shouldScopeUserLookupByAuthenticatedTenant() {
        UUID userId = UUID.randomUUID();

        service.findById(userId);

        verify(userRepository).findByIdAndInstanceId(userId, tenantA);
        verify(userRepository, never()).findById(userId);
    }

    // Los nombres de rol en BD NO llevan prefijo "ROLE_" (V13); el formulario envía role.name tal cual.

    @Test
    void shouldRejectAssigningSuperAdminRoleWhenCallerIsNotSuperAdmin() {
        UserDto dto = newUserDto(List.of("SUPER_ADMIN"));
        actAs("ROLE_ADMIN");

        assertThatThrownBy(() -> service.create(dto))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("asignar el rol SUPER_ADMIN");
        verify(userRepository, never()).save(any());
    }

    @Test
    void shouldRejectAssigningSuperAdminRoleEvenWithAuthorityPrefix() {
        UserDto dto = newUserDto(List.of("role_super_admin"));
        actAs("ROLE_ADMIN");

        assertThatThrownBy(() -> service.create(dto))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("asignar el rol SUPER_ADMIN");
    }

    @Test
    void shouldAllowSuperAdminToAssignSuperAdminRole() {
        UserDto dto = newUserDto(List.of("SUPER_ADMIN"));
        actAs("ROLE_SUPER_ADMIN");
        Role superAdmin = role("SUPER_ADMIN");
        when(roleRepository.findVisibleByName("SUPER_ADMIN", tenantA)).thenReturn(Optional.of(superAdmin));
        when(instanceRepository.findById(tenantA)).thenReturn(Optional.of(new io.blocktics.auth.domain.Instance()));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        UserDto created = service.create(dto);

        assertThat(created.getRoleNames()).containsExactly("SUPER_ADMIN");
    }

    @Test
    void shouldRejectDeletingSuperAdminWhenCallerIsNotSuperAdmin() {
        UUID userId = givenSuperAdminTarget();
        actAs("ROLE_ADMIN");

        assertThatThrownBy(() -> service.delete(userId))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("eliminar a un SUPER_ADMIN");
        verify(userRepository, never()).deleteById(any());
    }

    @Test
    void shouldRejectChangingStatusOfSuperAdminWhenCallerIsNotSuperAdmin() {
        UUID userId = givenSuperAdminTarget();
        actAs("ROLE_ADMIN");

        assertThatThrownBy(() -> service.changeStatus(userId, User.UserStatus.INACTIVE))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("SUPER_ADMIN");
        verify(userRepository, never()).save(any());
    }

    @Test
    void shouldRejectUpdatingSuperAdminWhenCallerIsNotSuperAdmin() {
        UUID userId = givenSuperAdminTarget();
        actAs("ROLE_ADMIN");
        UserDto dto = new UserDto();
        dto.setNewPassword("OtroSecreto123!");

        assertThatThrownBy(() -> service.update(userId, dto))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("modificar a un SUPER_ADMIN");
        verify(userRepository, never()).save(any());
    }

    @Test
    void assignableRolesHideSuperAdminFromNonSuperAdmin() {
        when(roleRepository.findVisible(tenantA)).thenReturn(List.of(role("SUPER_ADMIN"), role("ADMIN"), role("EDITOR")));
        actAs("ROLE_ADMIN");

        assertThat(service.findAssignableRoles()).extracting(Role::getName).containsExactly("ADMIN", "EDITOR");
    }

    @Test
    void assignableRolesIncludeSuperAdminForSuperAdmin() {
        when(roleRepository.findVisible(tenantA)).thenReturn(List.of(role("SUPER_ADMIN"), role("ADMIN")));
        actAs("ROLE_SUPER_ADMIN");

        assertThat(service.findAssignableRoles()).extracting(Role::getName).containsExactly("SUPER_ADMIN", "ADMIN");
    }

    @Test
    void rolesFromAnotherInstanceAreNotAssigned() {
        UserDto dto = newUserDto(List.of("REVISOR_DE_B"));
        actAs("ADMIN");
        when(roleRepository.findVisibleByName("REVISOR_DE_B", tenantA)).thenReturn(Optional.empty());
        when(instanceRepository.findById(tenantA)).thenReturn(Optional.of(new io.blocktics.auth.domain.Instance()));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.create(dto).getRoleNames()).isEmpty();
    }

    private UserDto newUserDto(List<String> roleNames) {
        UserDto dto = new UserDto();
        dto.setUsername("testuser");
        dto.setEmail("test@test.com");
        dto.setNewPassword("Secret123!");
        dto.setRoleNames(roleNames);
        return dto;
    }

    private UUID givenSuperAdminTarget() {
        UUID userId = UUID.randomUUID();
        User targetUser = new User();
        targetUser.setRoles(List.of(role("SUPER_ADMIN")));
        when(userRepository.findByIdAndInstanceId(userId, tenantA)).thenReturn(Optional.of(targetUser));
        return userId;
    }

    private void actAs(String authority) {
        when(platformAPI.currentUser()).thenReturn(
            new UserContext(UUID.randomUUID(), "actor", "actor@test.com", Set.of(authority), tenantA, null));
    }

    private static Role role(String name) {
        Role r = new Role();
        r.setId(UUID.randomUUID());
        r.setName(name);
        return r;
    }
}
