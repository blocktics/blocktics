package io.blocktics.auth.service;

import io.blocktics.auth.domain.LoginAttempt;
import io.blocktics.auth.repository.LoginAttemptRepository;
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

@Service
public class LoginAttemptService {

    private static final Logger log = LoggerFactory.getLogger(LoginAttemptService.class);

    private final LoginAttemptRepository loginAttemptRepository;
    private final SecurityAuditService securityAuditService;

    @Value("${security.login.max-attempts:5}")
    private int maxAttempts;

    @Value("${security.login.lockout-minutes:15}")
    private int lockoutMinutes;

    @Value("${security.login.brute-force-threshold:10}")
    private int bruteForceThreshold;

    @Value("${security.login.brute-force-window-minutes:30}")
    private int bruteForceWindowMinutes;

    public LoginAttemptService(LoginAttemptRepository loginAttemptRepository,
                                SecurityAuditService securityAuditService) {
        this.loginAttemptRepository = loginAttemptRepository;
        this.securityAuditService = securityAuditService;
    }

    @Transactional
    public void recordFailedAttempt(String username, String ipAddress, String userAgent) {
        log.warn("Intento de login fallido para usuario: {}", username);

        LoginAttempt attempt = loginAttemptRepository.findById(username)
            .orElse(createNewAttempt(username));

        if (attempt.isLocked()) {
            log.warn("Usuario {} ya está bloqueado. Minutos restantes: {}", username, attempt.getMinutesUntilUnlock());
            securityAuditService.logSecurityEvent(
                SecurityAuditService.SecurityEvent.LOGIN_BLOCKED,
                username, ipAddress, userAgent,
                Map.of("reason", "Cuenta ya bloqueada", "minutes_remaining", attempt.getMinutesUntilUnlock()));
            return;
        }

        attempt.recordFailedAttempt(maxAttempts, lockoutMinutes);

        if (attempt.isLocked()) {
            log.warn("Cuenta {} bloqueada por {} minutos después de {} intentos", username, lockoutMinutes, attempt.getAttempts());
            securityAuditService.logSecurityEvent(
                SecurityAuditService.SecurityEvent.ACCOUNT_LOCKED,
                username, ipAddress, userAgent,
                Map.of("attempts", attempt.getAttempts(), "lockout_minutes", lockoutMinutes,
                       "reason", "Múltiples intentos fallidos"));
        }

        if (attempt.isBruteForceAttack(bruteForceThreshold, bruteForceWindowMinutes)) {
            log.error("POSIBLE ATAQUE DE FUERZA BRUTA detectado para usuario: {}", username);
            securityAuditService.logSecurityEvent(
                SecurityAuditService.SecurityEvent.SUSPICIOUS_ACTIVITY,
                username, ipAddress, userAgent,
                Map.of("attack_type", "BRUTE_FORCE", "total_attempts", attempt.getTotalFailedAttempts(),
                       "time_window_minutes", bruteForceWindowMinutes));
        }

        loginAttemptRepository.save(attempt);
    }

    @Transactional
    public void recordSuccessfulLogin(String username, String ipAddress, String userAgent) {
        Optional<LoginAttempt> attemptOpt = loginAttemptRepository.findById(username);

        if (attemptOpt.isPresent()) {
            LoginAttempt attempt = attemptOpt.get();
            boolean wasLocked = attempt.isLocked();
            attempt.recordSuccessfulLogin();
            loginAttemptRepository.save(attempt);

            if (wasLocked) {
                log.info("Cuenta {} desbloqueada automáticamente por login exitoso", username);
                securityAuditService.logSecurityEvent(
                    SecurityAuditService.SecurityEvent.ACCOUNT_UNLOCKED,
                    username, ipAddress, userAgent,
                    Map.of("reason", "Login exitoso"));
            }
        }
    }

    public boolean isAccountLocked(String username) {
        Optional<LoginAttempt> attempt = loginAttemptRepository.findById(username);
        return attempt.map(LoginAttempt::isLocked).orElse(false);
    }

    public Optional<LoginAttempt> getAttemptInfo(String username) {
        return loginAttemptRepository.findById(username);
    }

    @Transactional
    public boolean forceUnlockAccount(String username, String adminUsername, String reason) {
        Optional<LoginAttempt> attemptOpt = loginAttemptRepository.findById(username);
        if (attemptOpt.isEmpty()) return false;

        LoginAttempt attempt = attemptOpt.get();
        if (!attempt.isLocked()) return false;

        attempt.setLockoutUntil(null);
        attempt.setAttempts(0);
        loginAttemptRepository.save(attempt);

        log.info("Cuenta {} desbloqueada manualmente por {}: {}", username, adminUsername, reason);
        securityAuditService.logSecurityEvent(
            SecurityAuditService.SecurityEvent.ACCOUNT_UNLOCKED,
            username, "system", "admin_action",
            Map.of("admin_username", adminUsername, "reason", reason, "manual_unlock", true));

        return true;
    }

    public SecurityStats getSecurityStats() {
        LocalDateTime now = LocalDateTime.now();
        long lockedAccounts = loginAttemptRepository.findLockedAccounts(now).size();
        long failedAttempts24h = loginAttemptRepository.countRecentFailedAttempts(now.minusHours(24));
        List<LoginAttempt> highRiskAccounts = loginAttemptRepository.findHighRiskAccounts(bruteForceThreshold);

        return new SecurityStats(lockedAccounts, failedAttempts24h, highRiskAccounts.size(), now);
    }

    @Scheduled(fixedRate = 300000)
    @Transactional
    public void cleanupExpiredLocks() {
        int unlocked = loginAttemptRepository.unlockExpiredAccounts(LocalDateTime.now());
        if (unlocked > 0) log.info("Limpiados {} bloqueos expirados", unlocked);
    }

    /**
     * Cada hora audita las cuentas de alto riesgo con intentos fallidos en esa hora. El total de fallos es
     * acumulado: sin la ventana, una cuenta que falló mucho alguna vez se auditaría cada hora para siempre.
     */
    @Scheduled(fixedRate = 3600000)
    public void detectSuspiciousPatterns() {
        List<LoginAttempt> highRisk = loginAttemptRepository.findHighRiskAccountsActiveSince(
            bruteForceThreshold * 2, LocalDateTime.now().minusHours(1));
        if (!highRisk.isEmpty()) {
            log.warn("{} cuentas con alto riesgo detectadas", highRisk.size());
            highRisk.forEach(account -> securityAuditService.logSecurityEvent(
                SecurityAuditService.SecurityEvent.SUSPICIOUS_ACTIVITY,
                account.getUsername(), "system", "scheduled_check",
                Map.of("risk_level", "HIGH", "total_failed_attempts", account.getTotalFailedAttempts(),
                       "is_locked", account.isLocked())));
        }
    }

    private LoginAttempt createNewAttempt(String username) {
        return LoginAttempt.builder()
            .username(username)
            .attempts(0)
            .totalFailedAttempts(0)
            .lastAttemptAt(LocalDateTime.now())
            .firstAttemptAt(LocalDateTime.now())
            .build();
    }

    public static class SecurityStats {
        private final long lockedAccounts;
        private final long failedAttempts24h;
        private final int highRiskAccounts;
        private final LocalDateTime generatedAt;

        public SecurityStats(long lockedAccounts, long failedAttempts24h, int highRiskAccounts, LocalDateTime generatedAt) {
            this.lockedAccounts = lockedAccounts;
            this.failedAttempts24h = failedAttempts24h;
            this.highRiskAccounts = highRiskAccounts;
            this.generatedAt = generatedAt;
        }

        public long getLockedAccounts() { return lockedAccounts; }
        public long getFailedAttempts24h() { return failedAttempts24h; }
        public int getHighRiskAccounts() { return highRiskAccounts; }
        public LocalDateTime getGeneratedAt() { return generatedAt; }
    }
}
