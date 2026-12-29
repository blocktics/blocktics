package io.blocktics.auth.service;

import io.blocktics.auth.domain.Instance;
import io.blocktics.auth.domain.Role;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DefaultAccountGuardTest {

    private static final String V13_ADMIN = "$2a$12$a1B2c3D4e5F6g7H8i9J0ku1A2B3C4D5E6F7G8H9I0J1K2L3M4N5O6";
    private static final String V25_ADMIN = "$2a$12$4gSa/V5aewCvCU2Y.CVwUOETp9/87kW1Ja5P5mGMNSZeNbzHU9/d6";

    private final UserRepository repository = mock(UserRepository.class);
    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final Instance instance = instance();

    @Test
    void deactivatesPlaceholderAccountsEvenWithoutAnotherAdmin() {
        User admin = user("admin", V13_ADMIN, "ADMIN", instance);
        run(admin);
        assertThat(admin.getStatus()).isEqualTo(User.UserStatus.INACTIVE);
    }

    @Test
    void deactivatesPublishedPasswordWhenAnotherAdminExists() {
        User admin = user("admin", V25_ADMIN, "ADMIN", instance);
        User own = user("maria", encoder.encode("Propia-Clave#81"), "ADMIN", instance);
        run(admin, own);
        assertThat(admin.getStatus()).isEqualTo(User.UserStatus.INACTIVE);
        assertThat(own.getStatus()).isEqualTo(User.UserStatus.ACTIVE);
    }

    @Test
    void keepsTheOnlyAdminOfAnInstanceWithPublishedPassword() {
        User admin = user("admin", V25_ADMIN, "ADMIN", instance);
        User otherTenant = user("maria", encoder.encode("Propia-Clave#81"), "ADMIN", instance());
        User editor = user("editor", encoder.encode(DefaultCredentials.EDITOR_PASSWORD), "EDITOR", instance);
        run(admin, otherTenant, editor);
        assertThat(admin.getStatus()).isEqualTo(User.UserStatus.ACTIVE);
        assertThat(editor.getStatus()).isEqualTo(User.UserStatus.INACTIVE);
    }

    @ParameterizedTest
    @CsvSource({"superadmin,BlockTics#2025", "admin,Admin1234!", "admin,CambiaEstaClave!2026", "editor,Editor1234!",
        "viewer,Viewer1234!", "guest,Guest1234!"})
    void recognizesEveryPasswordEverPublished(String username, String password) {
        User account = user(username, encoder.encode(password), "VIEWER", instance);
        run(account);
        assertThat(account.getStatus()).isEqualTo(User.UserStatus.INACTIVE);
        assertThat(new DefaultAccountPolicy(encoder, true, false).mustChangePassword(account)).isTrue();
        assertThat(new DefaultAccountPolicy(encoder, false, false).mustChangePassword(account)).isFalse();
    }

    @Test
    void anAdminDoesNotReplaceTheOnlySuperAdmin() {
        User superadmin = user("superadmin", V25_ADMIN, "SUPER_ADMIN", instance);
        User own = user("maria", encoder.encode("Propia-Clave#81"), "ADMIN", instance);
        run(superadmin, own);
        assertThat(superadmin.getStatus()).isEqualTo(User.UserStatus.ACTIVE);
    }

    @Test
    void keepsOnlyTheHighestAccountWhenSeveralShareThePublishedPassword() {
        User admin = user("admin", V25_ADMIN, "ADMIN", instance);
        User superadmin = user("superadmin", V25_ADMIN, "SUPER_ADMIN", instance);
        run(admin, superadmin);
        assertThat(superadmin.getStatus()).isEqualTo(User.UserStatus.ACTIVE);
        assertThat(admin.getStatus()).isEqualTo(User.UserStatus.INACTIVE);
    }

    @Test
    void leavesAccountsWithTheirOwnPassword() {
        User admin = user("admin", encoder.encode("Propia-Clave#81"), "SUPER_ADMIN", instance);
        run(admin);
        assertThat(admin.getStatus()).isEqualTo(User.UserStatus.ACTIVE);
        verify(repository, never()).save(any());
    }

    @Test
    void doesNothingInDevelopment() {
        guard(false, false).run();
        guard(true, true).afterSingletonsInstantiated();
        verifyNoInteractions(repository);
    }

    private void run(User... users) {
        when(repository.findByUsernameIn(anyCollection())).thenReturn(Arrays.stream(users)
            .filter(u -> DefaultCredentials.USERNAMES.contains(u.getUsername())).toList());
        when(repository.findActiveByRoleNames(anyCollection())).thenReturn(Arrays.stream(users)
            .filter(u -> u.getRoles().stream().anyMatch(r -> r.getName().endsWith("ADMIN"))).toList());
        guard(true, false).run();
    }

    private DefaultAccountGuard guard(boolean deactivate, boolean seedDevData) {
        return new DefaultAccountGuard(repository, new DefaultAccountPolicy(encoder, deactivate, seedDevData),
            mock(SecurityAuditService.class));
    }

    private static Instance instance() {
        Instance instance = new Instance();
        instance.setId(UUID.randomUUID());
        return instance;
    }

    private static User user(String username, String hash, String role, Instance instance) {
        return User.builder().id(UUID.randomUUID()).username(username).passwordHash(hash)
            .status(User.UserStatus.ACTIVE).instance(instance)
            .roles(List.of(Role.builder().name(role).build())).build();
    }
}
