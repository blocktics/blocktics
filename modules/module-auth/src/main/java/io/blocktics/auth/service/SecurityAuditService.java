package io.blocktics.auth.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.time.Duration;

@Service
public class SecurityAuditService {

    private static final Logger log = LoggerFactory.getLogger(SecurityAuditService.class);
    private static final String AUDIT_PREFIX = "audit:security:";

    private final RedisTemplate<String, String> redisTemplate;

    public SecurityAuditService(RedisTemplate<String, String> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public enum SecurityEvent {
        LOGIN_SUCCESS("Login exitoso"),
        LOGIN_FAILED("Intento de login fallido"),
        LOGIN_BLOCKED("Login bloqueado por intentos fallidos"),
        LOGOUT("Logout realizado"),
        PASSWORD_CHANGE("Cambio de contraseña"),
        PASSWORD_RESET_REQUEST("Solicitud de reseteo de contraseña"),
        PASSWORD_RESET_SUCCESS("Reseteo de contraseña exitoso"),
        TOKEN_BLACKLISTED("Token agregado a blacklist"),
        TOKEN_VALIDATION_FAILED("Validación de token fallida"),
        INTROSPECTION("Introspection de token"),
        SUSPICIOUS_ACTIVITY("Actividad sospechosa detectada"),
        ACCOUNT_LOCKED("Cuenta bloqueada"),
        ACCOUNT_UNLOCKED("Cuenta desbloqueada"),
        DEFAULT_ACCOUNT_DISABLED("Cuenta por defecto desactivada"),
        PASSKEY_ADDED("Passkey añadida"),
        PASSKEY_REMOVED("Passkey quitada"),
        API_TOKEN_CREATED("Token de API creado"),
        API_TOKEN_REVOKED("Token de API revocado"),
        SETUP_UNLOCKED("Asistente de instalación desbloqueado"),
        SETUP_COMPLETED("Primer administrador creado");

        private final String description;

        SecurityEvent(String description) { this.description = description; }
        public String getDescription() { return description; }
    }

    public void logSecurityEvent(SecurityEvent event, UUID userId, String username,
                                 String ipAddress, String userAgent, Map<String, Object> metadata) {
        UUID id = UUID.randomUUID();
        String sanitizedIp = sanitizeIpAddress(ipAddress);
        String sanitizedUa = sanitizeUserAgent(userAgent);
        Map<String, Object> sanitizedMeta = sanitizeMetadata(metadata);
        String severity = calculateSeverity(event);

        log.info("SECURITY_AUDIT: event={} userId={} username={} ip={} severity={} timestamp={} metadata={}",
            event.name(), userId, username, sanitizedIp, severity, LocalDateTime.now(), sanitizedMeta);

        storeAuditLog(id, event, userId, username, sanitizedIp, sanitizedUa, sanitizedMeta, severity);
    }

    public void logSecurityEvent(SecurityEvent event, UUID userId, String ipAddress,
                                 String userAgent, Map<String, Object> metadata) {
        logSecurityEvent(event, userId, null, ipAddress, userAgent, metadata);
    }

    public void logSecurityEvent(SecurityEvent event, String username, String ipAddress,
                                 String userAgent, Map<String, Object> metadata) {
        logSecurityEvent(event, null, username, ipAddress, userAgent, metadata);
    }

    private void storeAuditLog(UUID id, SecurityEvent event, UUID userId, String username,
                                String ipAddress, String userAgent, Map<String, Object> metadata, String severity) {
        try {
            String key = AUDIT_PREFIX + id;
            redisTemplate.opsForHash().put(key, "eventType", event.name());
            redisTemplate.opsForHash().put(key, "eventDescription", event.getDescription());
            redisTemplate.opsForHash().put(key, "userId", userId != null ? userId.toString() : "");
            redisTemplate.opsForHash().put(key, "username", username != null ? username : "");
            redisTemplate.opsForHash().put(key, "ipAddress", ipAddress);
            redisTemplate.opsForHash().put(key, "userAgent", userAgent);
            redisTemplate.opsForHash().put(key, "severity", severity);
            redisTemplate.opsForHash().put(key, "timestamp", LocalDateTime.now().toString());

            if (metadata != null && !metadata.isEmpty()) {
                redisTemplate.opsForHash().put(key, "metadata",
                    new tools.jackson.databind.json.JsonMapper().writeValueAsString(metadata));
            }

            redisTemplate.expire(key, Duration.ofDays(90));
        } catch (Exception e) {
            log.error("Error almacenando log de auditoría en Redis: {}", e.getMessage());
        }
    }

    private String calculateSeverity(SecurityEvent event) {
        return switch (event) {
            case LOGIN_FAILED, TOKEN_VALIDATION_FAILED -> "MEDIUM";
            case LOGIN_BLOCKED, ACCOUNT_LOCKED, SUSPICIOUS_ACTIVITY -> "HIGH";
            case PASSWORD_RESET_REQUEST -> "LOW";
            default -> "INFO";
        };
    }

    private String sanitizeIpAddress(String ipAddress) {
        if (ipAddress == null) return "unknown";
        if (ipAddress.contains(".")) {
            String[] parts = ipAddress.split("\\.");
            if (parts.length == 4) return parts[0] + "." + parts[1] + "." + parts[2] + ".xxx";
        }
        return ipAddress.length() > 8 ? ipAddress.substring(0, 8) + "..." : ipAddress;
    }

    private String sanitizeUserAgent(String userAgent) {
        if (userAgent == null) return "unknown";
        return userAgent.length() > 100 ? userAgent.substring(0, 100) + "..." : userAgent;
    }

    private Map<String, Object> sanitizeMetadata(Map<String, Object> metadata) {
        if (metadata == null) return Map.of();
        Map<String, Object> sanitized = new HashMap<>(metadata);
        sanitized.remove("password");
        sanitized.remove("token");
        sanitized.remove("secret");
        sanitized.remove("key");
        return sanitized;
    }
}
