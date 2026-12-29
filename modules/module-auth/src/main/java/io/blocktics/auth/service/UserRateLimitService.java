package io.blocktics.auth.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Map;
import java.util.Set;

@Service
public class UserRateLimitService {

    private static final Logger log = LoggerFactory.getLogger(UserRateLimitService.class);

    private final RedisTemplate<String, String> redisTemplate;
    private final SecurityAuditService securityAuditService;

    public UserRateLimitService(RedisTemplate<String, String> redisTemplate,
                                 SecurityAuditService securityAuditService) {
        this.redisTemplate = redisTemplate;
        this.securityAuditService = securityAuditService;
    }

    private static final Map<String, RateLimitConfig> DEFAULT_LIMITS = Map.of(
        "LOGIN", new RateLimitConfig(5, Duration.ofMinutes(15), "Intento de login"),
        "PASSWORD_RESET", new RateLimitConfig(3, Duration.ofHours(1), "Solicitud de reseteo"),
        "API_CALL", new RateLimitConfig(100, Duration.ofMinutes(1), "Llamada a API"),
        "TOKEN_REFRESH", new RateLimitConfig(10, Duration.ofMinutes(5), "Refresco de token"),
        "LOGOUT", new RateLimitConfig(20, Duration.ofMinutes(1), "Logout")
    );

    public boolean isAllowed(String username, String action) {
        return isAllowed(username, action, null, null);
    }

    public boolean isAllowed(String username, String action, String ipAddress, String userAgent) {
        if (username == null || action == null) return false;

        RateLimitConfig config = DEFAULT_LIMITS.getOrDefault(action.toUpperCase(),
            new RateLimitConfig(10, Duration.ofMinutes(1), "Acción genérica"));

        String key = generateKey(username, action);
        String attemptsKey = key + ":attempts";
        String blockedKey = key + ":blocked";

        try {
            Boolean isBlocked = redisTemplate.hasKey(blockedKey);
            if (Boolean.TRUE.equals(isBlocked)) {
                log.warn("Rate limit activo para usuario {} acción {}", username, action);
                if (ipAddress != null) {
                    securityAuditService.logSecurityEvent(
                        SecurityAuditService.SecurityEvent.SUSPICIOUS_ACTIVITY,
                        username, ipAddress, userAgent,
                        Map.of("action", action, "reason", "RATE_LIMIT_EXCEEDED", "blocked", true));
                }
                return false;
            }

            String attemptsStr = redisTemplate.opsForValue().get(attemptsKey);
            int attempts = attemptsStr != null ? Integer.parseInt(attemptsStr) : 0;
            attempts++;
            redisTemplate.opsForValue().set(attemptsKey, String.valueOf(attempts), config.getWindow());

            if (attempts > config.getMaxAttempts()) {
                redisTemplate.opsForValue().set(blockedKey, "1", config.getBlockDuration());
                log.warn("RATE LIMIT EXCEDIDO - Usuario: {} Acción: {} Intentos: {}", username, action, attempts);
                if (ipAddress != null) {
                    securityAuditService.logSecurityEvent(
                        SecurityAuditService.SecurityEvent.SUSPICIOUS_ACTIVITY,
                        username, ipAddress, userAgent,
                        Map.of("action", action, "attempts", attempts,
                               "limit", config.getMaxAttempts(), "reason", "RATE_LIMIT_EXCEEDED"));
                }
                return false;
            }

            return true;
        } catch (Exception e) {
            log.error("Error en rate limiting para usuario {}: {}", username, e.getMessage());
            return true;
        }
    }

    public RateLimitStatus getRateLimitStatus(String username, String action) {
        String key = generateKey(username, action);
        String attemptsStr = redisTemplate.opsForValue().get(key + ":attempts");
        Boolean blocked = redisTemplate.hasKey(key + ":blocked");
        int attempts = attemptsStr != null ? Integer.parseInt(attemptsStr) : 0;
        RateLimitConfig config = DEFAULT_LIMITS.getOrDefault(action.toUpperCase(),
            new RateLimitConfig(10, Duration.ofMinutes(1), "Acción genérica"));
        return new RateLimitStatus(username, action, attempts, config.getMaxAttempts(),
            Boolean.TRUE.equals(blocked));
    }

    public GlobalRateLimitStats getGlobalStats() {
        try {
            Set<String> blockedKeys = redisTemplate.keys("ratelimit:*:blocked");
            Set<String> attemptKeys = redisTemplate.keys("ratelimit:*:attempts");
            long currentlyBlocked = blockedKeys != null ? blockedKeys.size() : 0;
            long activeLimits = attemptKeys != null ? attemptKeys.size() : 0;
            return new GlobalRateLimitStats(currentlyBlocked, activeLimits);
        } catch (Exception e) {
            log.error("Error obteniendo estadísticas globales de rate limit: {}", e.getMessage());
            return new GlobalRateLimitStats(0, 0);
        }
    }

    public void resetRateLimit(String username, String action) {
        String key = generateKey(username, action);
        redisTemplate.delete(key + ":attempts");
        redisTemplate.delete(key + ":blocked");
        log.info("Rate limit reseteado para usuario {} acción {}", username, action);
    }

    private String generateKey(String username, String action) {
        return "ratelimit:" + username + ":" + action.toLowerCase();
    }

    public record RateLimitStatus(String username, String action, int currentAttempts,
                                   int maxAttempts, boolean blocked) {}

    public record GlobalRateLimitStats(long currentlyBlocked, long activeLimits) {}

    private static class RateLimitConfig {
        private final int maxAttempts;
        private final Duration window;
        private final Duration blockDuration;
        private final String description;

        RateLimitConfig(int maxAttempts, Duration window, String description) {
            this.maxAttempts = maxAttempts;
            this.window = window;
            this.blockDuration = window.multipliedBy(2);
            this.description = description;
        }

        int getMaxAttempts() { return maxAttempts; }
        Duration getWindow() { return window; }
        Duration getBlockDuration() { return blockDuration; }
        String getDescription() { return description; }
    }
}
