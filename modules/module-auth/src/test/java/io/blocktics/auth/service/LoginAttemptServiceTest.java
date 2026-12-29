package io.blocktics.auth.service;

import io.blocktics.auth.domain.LoginAttempt;
import io.blocktics.auth.repository.LoginAttemptRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class LoginAttemptServiceTest {

    private LoginAttemptRepository repository;
    private SecurityAuditService auditService;
    private LoginAttemptService service;
    private AtomicReference<LoginAttempt> storedAttempt;

    @BeforeEach
    void setUp() {
        repository = mock(LoginAttemptRepository.class);
        auditService = mock(SecurityAuditService.class);
        service = new LoginAttemptService(repository, auditService);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "maxAttempts", 5);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "lockoutMinutes", 15);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "bruteForceThreshold", 10);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "bruteForceWindowMinutes", 30);
        storedAttempt = new AtomicReference<>();
        when(repository.findById("ana")).thenAnswer(invocation -> Optional.ofNullable(storedAttempt.get()));
        when(repository.save(any(LoginAttempt.class))).thenAnswer(invocation -> {
            LoginAttempt attempt = invocation.getArgument(0);
            storedAttempt.set(attempt);
            return attempt;
        });
    }

    @Test
    void shouldLockAccountAfterFiveFailedAttempts() {
        for (int i = 0; i < 5; i++) {
            service.recordFailedAttempt("ana", "192.168.1.5", "JUnit");
        }

        assertThat(service.isAccountLocked("ana")).isTrue();
        assertThat(storedAttempt.get().getAttempts()).isEqualTo(5);
        verify(auditService).logSecurityEvent(
            eq(SecurityAuditService.SecurityEvent.ACCOUNT_LOCKED),
            eq("ana"), eq("192.168.1.5"), eq("JUnit"), anyMap());
    }

    @Test
    void shouldNotIncrementAlreadyLockedAccount() {
        for (int i = 0; i < 5; i++) {
            service.recordFailedAttempt("ana", "192.168.1.5", "JUnit");
        }
        clearInvocations(repository);

        service.recordFailedAttempt("ana", "192.168.1.5", "JUnit");

        assertThat(storedAttempt.get().getAttempts()).isEqualTo(5);
        verify(repository, never()).save(any());
        verify(auditService).logSecurityEvent(
            eq(SecurityAuditService.SecurityEvent.LOGIN_BLOCKED),
            eq("ana"), eq("192.168.1.5"), eq("JUnit"), anyMap());
    }

    @Test
    void shouldResetCurrentAttemptsAfterSuccessfulLogin() {
        service.recordFailedAttempt("ana", "192.168.1.5", "JUnit");
        service.recordSuccessfulLogin("ana", "192.168.1.5", "JUnit");

        assertThat(storedAttempt.get().getAttempts()).isZero();
        assertThat(storedAttempt.get().isLocked()).isFalse();
        assertThat(storedAttempt.get().getLastSuccessfulLogin()).isNotNull();
    }

    @Test
    void suspiciousPatternsOnlyLookAtTheLastHour() {
        org.mockito.Mockito.when(repository.findHighRiskAccountsActiveSince(org.mockito.ArgumentMatchers.eq(20),
            org.mockito.ArgumentMatchers.any())).thenReturn(java.util.List.of());

        service.detectSuspiciousPatterns();

        org.mockito.ArgumentCaptor<java.time.LocalDateTime> since = org.mockito.ArgumentCaptor.forClass(java.time.LocalDateTime.class);
        org.mockito.Mockito.verify(repository).findHighRiskAccountsActiveSince(org.mockito.ArgumentMatchers.eq(20), since.capture());
        org.assertj.core.api.Assertions.assertThat(since.getValue())
            .isBetween(java.time.LocalDateTime.now().minusMinutes(61), java.time.LocalDateTime.now().minusMinutes(59));
        org.mockito.Mockito.verify(repository, org.mockito.Mockito.never()).findHighRiskAccounts(org.mockito.ArgumentMatchers.anyInt());
        org.mockito.Mockito.verifyNoInteractions(auditService);
    }
}
