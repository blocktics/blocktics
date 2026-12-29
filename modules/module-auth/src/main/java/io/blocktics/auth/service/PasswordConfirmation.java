package io.blocktics.auth.service;

import io.blocktics.auth.domain.User;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Vuelve a pedir la contraseña dentro de una sesión abierta. Todas las pantallas comparten el mismo límite por cuenta,
 * para que una sesión robada no sirva para adivinarla.
 */
@Service
public class PasswordConfirmation {

    static final int MAX_ATTEMPTS = 5;

    public enum Result { CONFIRMED, WRONG, BLOCKED }

    private final PasswordEncoder passwordEncoder;
    private final AttemptLimiter limiter;
    private final SecurityAuditService auditService;

    public PasswordConfirmation(PasswordEncoder passwordEncoder, AttemptLimiter limiter, SecurityAuditService auditService) {
        this.passwordEncoder = passwordEncoder;
        this.limiter = limiter;
        this.auditService = auditService;
    }

    public Result confirm(User user, String password, String ip, String userAgent) {
        String key = "ratelimit:password-confirm:" + user.getId();
        if (!limiter.allow(key, MAX_ATTEMPTS)) {
            audit(user, ip, userAgent, "PASSWORD_CONFIRM_BLOCKED");
            return Result.BLOCKED;
        }
        if (password == null || !passwordEncoder.matches(password, user.getPasswordHash())) {
            audit(user, ip, userAgent, "PASSWORD_CONFIRM_FAILED");
            return Result.WRONG;
        }
        limiter.reset(key);
        return Result.CONFIRMED;
    }

    private void audit(User user, String ip, String userAgent, String reason) {
        auditService.logSecurityEvent(SecurityAuditService.SecurityEvent.SUSPICIOUS_ACTIVITY, user.getId(), ip, userAgent,
            Map.of("reason", reason));
    }
}
