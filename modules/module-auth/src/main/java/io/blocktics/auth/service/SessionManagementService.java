package io.blocktics.auth.service;

import io.blocktics.auth.domain.UserSession;
import io.blocktics.auth.repository.UserSessionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class SessionManagementService {

    private static final Logger log = LoggerFactory.getLogger(SessionManagementService.class);

    private final UserSessionRepository sessionRepository;
    private final TokenBlacklistService tokenBlacklistService;
    private final SecurityAuditService securityAuditService;
    private final JwtService jwtService;

    @Value("${security.session.max-concurrent:3}")
    private int maxConcurrentSessions;

    @Value("${security.session.timeout-minutes:60}")
    private int sessionTimeoutMinutes;

    @Value("${security.session.inactivity-timeout-minutes:30}")
    private int inactivityTimeoutMinutes;

    public SessionManagementService(UserSessionRepository sessionRepository,
                                     TokenBlacklistService tokenBlacklistService,
                                     SecurityAuditService securityAuditService,
                                     JwtService jwtService) {
        this.sessionRepository = sessionRepository;
        this.tokenBlacklistService = tokenBlacklistService;
        this.securityAuditService = securityAuditService;
        this.jwtService = jwtService;
    }

    @Transactional
    public UserSession createSession(UUID userId, String username, String token,
                                     String ipAddress, String userAgent) {
        long activeSessions = sessionRepository.countActiveSessionsByUserId(userId, LocalDateTime.now());

        if (activeSessions >= maxConcurrentSessions) {
            log.warn("Usuario {} ha alcanzado el límite de sesiones concurrentes ({})", username, maxConcurrentSessions);
            terminateOldestSession(userId, "SESSION_LIMIT_EXCEEDED");
            securityAuditService.logSecurityEvent(
                SecurityAuditService.SecurityEvent.SUSPICIOUS_ACTIVITY,
                userId, ipAddress, userAgent,
                Map.of("reason", "Máximo sesiones concurrentes excedido", "max_sessions", maxConcurrentSessions));
        }

        UserSession session = UserSession.builder()
            .sessionToken(token)
            .userId(userId)
            .username(username)
            .ipAddress(ipAddress)
            .userAgent(userAgent)
            .deviceFingerprint(UserSession.generateDeviceFingerprint(userAgent, ipAddress))
            .createdAt(LocalDateTime.now())
            .lastActivityAt(LocalDateTime.now())
            .expiresAt(LocalDateTime.now().plusMinutes(sessionTimeoutMinutes))
            .active(true)
            .build();

        sessionRepository.save(session);
        log.info("Nueva sesión creada para usuario {} desde IP {}", username, ipAddress);
        return session;
    }

    @Transactional
    public boolean updateSessionActivity(String token) {
        Optional<UserSession> sessionOpt = sessionRepository.findBySessionToken(token);
        if (sessionOpt.isEmpty()) return false;

        UserSession session = sessionOpt.get();
        if (!session.isActive()) return false;

        session.updateActivity();
        if (session.getMinutesUntilExpiration() < 10) {
            session.extendExpiration(sessionTimeoutMinutes);
        }

        sessionRepository.save(session);
        return true;
    }

    public boolean isSessionValid(String token) {
        Optional<UserSession> session = sessionRepository.findBySessionToken(token);
        return session.isPresent() && session.get().isActive();
    }

    public Optional<UserSession> getSessionInfo(String token) {
        return sessionRepository.findBySessionToken(token);
    }

    public List<UserSession> getActiveSessions(UUID userId) {
        return sessionRepository.findActiveSessionsByUserId(userId, LocalDateTime.now());
    }

    @Transactional
    public boolean terminateSession(UUID sessionId, String reason, String terminatedBy) {
        Optional<UserSession> sessionOpt = sessionRepository.findById(sessionId);
        if (sessionOpt.isEmpty()) return false;

        UserSession session = sessionOpt.get();
        if (!session.isActive()) return false;

        session.terminate(reason);
        sessionRepository.save(session);

        if ("SECURITY".equals(reason) || "SUSPICIOUS_ACTIVITY".equals(reason)) {
            long remainingTime = java.time.Duration.between(LocalDateTime.now(), session.getExpiresAt()).toMillis();
            if (remainingTime > 0) {
                tokenBlacklistService.blacklistToken(session.getSessionToken(), remainingTime);
            }
        }

        log.info("Sesión {} terminada: {} - Usuario: {}", sessionId, reason, session.getUsername());
        securityAuditService.logSecurityEvent(
            SecurityAuditService.SecurityEvent.LOGOUT,
            session.getUserId(), "system", "session_management",
            Map.of("session_id", sessionId.toString(), "reason", reason, "terminated_by", terminatedBy));

        return true;
    }

    /** El usuario cierra una de sus sesiones de API. {@code false} si no existe, ya terminó o es de otra cuenta. */
    @Transactional
    public boolean terminateOwnSession(UUID userId, UUID sessionId, String username) {
        Optional<UserSession> own = sessionRepository.findById(sessionId).filter(s -> userId.equals(s.getUserId()));
        if (own.isEmpty() || !terminateSession(sessionId, "USER_REQUEST", username)) return false;
        jwtService.revokeSession(own.get().getSessionToken());
        return true;
    }

    /** El usuario cierra todas sus sesiones de API, incluida la que usa para pedirlo. */
    @Transactional
    public int terminateAllOwnSessions(UUID userId, String username) {
        int terminated = terminateAllUserSessions(userId, "USER_REQUEST", username);
        jwtService.revokeAllSessions(userId);
        return terminated;
    }

    @Transactional
    public int terminateAllUserSessions(UUID userId, String reason, String terminatedBy) {
        int terminated = sessionRepository.terminateAllUserSessions(userId, LocalDateTime.now(), reason);

        if (terminated > 0) {
            log.info("Terminadas {} sesiones del usuario {}: {}", terminated, userId, reason);
            securityAuditService.logSecurityEvent(
                SecurityAuditService.SecurityEvent.SUSPICIOUS_ACTIVITY,
                userId, "system", "session_management",
                Map.of("sessions_terminated", terminated, "reason", reason, "terminated_by", terminatedBy));
        }

        return terminated;
    }

    private void terminateOldestSession(UUID userId, String reason) {
        List<UserSession> activeSessions = new java.util.ArrayList<>(
            sessionRepository.findActiveSessionsByUserId(userId, LocalDateTime.now()));
        if (!activeSessions.isEmpty()) {
            activeSessions.sort((s1, s2) -> s1.getCreatedAt().compareTo(s2.getCreatedAt()));
            terminateSession(activeSessions.get(0).getId(), reason, "SYSTEM");
        }
    }

    public SessionStats getSessionStats() {
        LocalDateTime now = LocalDateTime.now();
        Object[] stats = sessionRepository.getSessionStats(now).getFirst();
        return new SessionStats(count(stats[0]), count(stats[1]), count(stats[2]), now);
    }

    /** SUM devuelve null cuando no hay filas. */
    private static long count(Object value) {
        return value instanceof Number number ? number.longValue() : 0;
    }

    @Scheduled(fixedRate = 600000)
    @Transactional
    public void cleanupExpiredSessions() {
        int cleaned = sessionRepository.cleanupExpiredSessions(LocalDateTime.now());
        if (cleaned > 0) log.info("Limpiadas {} sesiones expiradas", cleaned);
    }

    /**
     * Termina sesiones sin actividad. <b>No está programada</b>: nada llama a {@link #updateSessionActivity}, así que
     * toda sesión parecería inactiva a los {@code inactivity-timeout-minutes} de iniciarse y se auditaría un cierre
     * falso. El vencimiento ya lo cubre {@link #cleanupExpiredSessions}. Volver a programarla cuando el filtro JWT
     * registre la actividad.
     */
    @Transactional
    public void cleanupInactiveSessions() {
        LocalDateTime inactiveSince = LocalDateTime.now().minusMinutes(inactivityTimeoutMinutes);
        List<UserSession> inactiveSessions = sessionRepository.findInactiveSessions(inactiveSince);
        for (UserSession session : inactiveSessions) {
            if (session.isActive()) {
                terminateSession(session.getId(), "INACTIVITY_TIMEOUT", "SYSTEM");
            }
        }
        if (!inactiveSessions.isEmpty()) {
            log.info("Terminadas {} sesiones por inactividad", inactiveSessions.size());
        }
    }

    public static class SessionStats {
        private final long totalSessions;
        private final long activeSessions;
        private final long expiredSessions;
        private final LocalDateTime generatedAt;

        public SessionStats(long totalSessions, long activeSessions, long expiredSessions, LocalDateTime generatedAt) {
            this.totalSessions = totalSessions;
            this.activeSessions = activeSessions;
            this.expiredSessions = expiredSessions;
            this.generatedAt = generatedAt;
        }

        public long getTotalSessions() { return totalSessions; }
        public long getActiveSessions() { return activeSessions; }
        public long getExpiredSessions() { return expiredSessions; }
        public LocalDateTime getGeneratedAt() { return generatedAt; }
    }
}
