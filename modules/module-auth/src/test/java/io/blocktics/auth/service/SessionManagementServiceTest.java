package io.blocktics.auth.service;

import io.blocktics.auth.domain.UserSession;
import io.blocktics.auth.repository.UserSessionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SessionManagementServiceTest {

    private UserSessionRepository repository;
    private TokenBlacklistService blacklistService;
    private SecurityAuditService auditService;
    private SessionManagementService service;
    private UUID userId;

    @BeforeEach
    void setUp() {
        repository = mock(UserSessionRepository.class);
        blacklistService = mock(TokenBlacklistService.class);
        auditService = mock(SecurityAuditService.class);
        service = new SessionManagementService(repository, blacklistService, auditService, mock(JwtService.class));
        org.springframework.test.util.ReflectionTestUtils.setField(service, "maxConcurrentSessions", 3);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "sessionTimeoutMinutes", 60);
        userId = UUID.randomUUID();
    }

    @Test
    void shouldTerminateOldestSessionWhenConcurrentLimitIsReached() {
        UserSession oldest = session(UUID.randomUUID(), "old", LocalDateTime.now().minusMinutes(20));
        when(repository.countActiveSessionsByUserId(eq(userId), any())).thenReturn(3L);
        when(repository.findActiveSessionsByUserId(eq(userId), any())).thenReturn(new java.util.ArrayList<>(List.of(oldest)));
        when(repository.findById(oldest.getId())).thenReturn(Optional.of(oldest));
        when(repository.save(any(UserSession.class))).thenAnswer(invocation -> invocation.getArgument(0));

        UserSession created = service.createSession(userId, "ana", "token-new", "10.0.0.1", "JUnit");

        assertThat(created.isActive()).isTrue();
        assertThat(oldest.isActive()).isFalse();
        assertThat(oldest.getTerminationReason()).isEqualTo("SESSION_LIMIT_EXCEEDED");
        verify(repository, atLeast(2)).save(any(UserSession.class));
    }

    @Test
    void shouldBlacklistTokenWhenSecuritySessionIsTerminated() {
        UserSession session = session(UUID.randomUUID(), "token", LocalDateTime.now().minusMinutes(1));
        when(repository.findById(session.getId())).thenReturn(Optional.of(session));

        assertThat(service.terminateSession(session.getId(), "SECURITY", "SYSTEM")).isTrue();

        verify(blacklistService).blacklistToken(eq("token"), longThat(value -> value > 0));
        assertThat(session.isActive()).isFalse();
    }

    @Test
    void shouldRejectActivityUpdateForMissingOrInactiveSession() {
        when(repository.findBySessionToken("missing")).thenReturn(Optional.empty());
        assertThat(service.updateSessionActivity("missing")).isFalse();

        UserSession inactive = session(UUID.randomUUID(), "inactive", LocalDateTime.now());
        inactive.terminate("USER_LOGOUT");
        when(repository.findBySessionToken("inactive")).thenReturn(Optional.of(inactive));
        assertThat(service.updateSessionActivity("inactive")).isFalse();
    }

    private UserSession session(UUID id, String token, LocalDateTime createdAt) {
        return UserSession.builder()
            .id(id).sessionToken(token).userId(userId).username("ana")
            .ipAddress("10.0.0.1").userAgent("JUnit")
            .createdAt(createdAt).lastActivityAt(createdAt)
            .expiresAt(LocalDateTime.now().plusMinutes(60)).active(true).build();
    }

    @Test
    void inactivityCleanupIsNotScheduledUntilActivityIsTracked() throws Exception {
        assertThat(SessionManagementService.class.getMethod("cleanupInactiveSessions")
            .isAnnotationPresent(org.springframework.scheduling.annotation.Scheduled.class)).isFalse();
        assertThat(SessionManagementService.class.getMethod("cleanupExpiredSessions")
            .isAnnotationPresent(org.springframework.scheduling.annotation.Scheduled.class)).isTrue();
    }
}
