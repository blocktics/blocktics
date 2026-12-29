package io.blocktics.auth.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class TokenBlacklistService {

    private static final Logger log = LoggerFactory.getLogger(TokenBlacklistService.class);
    private static final String BLACKLIST_PREFIX = "jwt:blacklist:";
    private static final String TOKEN_INFO_PREFIX = "jwt:info:";
    private static final String SESSION_PREFIX = "jwt:revoked-session:";
    private static final String USER_PREFIX = "jwt:revoked-user:";

    private final RedisTemplate<String, String> redisTemplate;

    public TokenBlacklistService(@Qualifier("redisTemplate") RedisTemplate<String, String> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public void blacklistToken(String token, long expirationMs) {
        if (token == null || token.trim().isEmpty()) {
            log.warn("Intento de blacklist con token nulo o vacío");
            return;
        }

        String cleanToken = token.trim();
        String blacklistKey = BLACKLIST_PREFIX + generateTokenHash(cleanToken);
        String infoKey = TOKEN_INFO_PREFIX + generateTokenHash(cleanToken);

        try {
            redisTemplate.opsForValue().set(blacklistKey, "revoked", Duration.ofMillis(expirationMs));
            // JwtService valida por jti: sin esta clave la revocación no surtiría efecto.
            String jti = jtiOf(cleanToken);
            if (jti != null) blacklistJti(jti, expirationMs);


            long auditRetentionMs = Math.max(expirationMs * 2, TimeUnit.DAYS.toMillis(30));
            redisTemplate.opsForHash().put(infoKey, "revoked_at", String.valueOf(System.currentTimeMillis()));
            redisTemplate.opsForHash().put(infoKey, "reason", "LOGOUT");
            redisTemplate.expire(infoKey, Duration.ofMillis(auditRetentionMs));

            log.info("Token agregado a blacklist. Expira en: {} ms", expirationMs);
        } catch (Exception e) {
            log.error("Error agregando token a blacklist: {}", e.getMessage(), e);
        }
    }

    public boolean isTokenBlacklisted(String token) {
        if (token == null || token.trim().isEmpty()) return true;

        String cleanToken = token.trim();
        String blacklistKey = BLACKLIST_PREFIX + generateTokenHash(cleanToken);

        try {
            Boolean exists = redisTemplate.hasKey(blacklistKey);
            return Boolean.TRUE.equals(exists);
        } catch (Exception e) {
            log.error("Error verificando blacklist: {}", e.getMessage(), e);
            return true;
        }
    }

    /**
     * El jti de un JWT, leído del payload sin verificar la firma: solo se usa con tokens que la plataforma emitió y
     * guardó (sesiones). {@code null} si no es un JWT o no trae jti.
     */
    static String jtiOf(String token) {
        return claimOf(token, "jti");
    }

    /** Un claim de texto, con las mismas condiciones que {@link #jtiOf}. */
    static String claimOf(String token, String claim) {
        String[] parts = token.split("\\.");
        if (parts.length < 2) return null;
        try {
            String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("\"" + claim + "\"\\s*:\\s*\"([^\"]+)\"").matcher(payload);
            return m.find() ? m.group(1) : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Revoca y consulta por jti; el JWT completo nunca se persiste. */
    public void blacklistJti(String jti, long expirationMs) {
        if (jti == null || jti.isBlank() || expirationMs <= 0) return;
        try {
            redisTemplate.opsForValue().set(BLACKLIST_PREFIX + jti, "revoked", Duration.ofMillis(expirationMs));
        } catch (Exception e) {
            log.error("Error agregando jti a blacklist: {}", e.getMessage());
            throw new IllegalStateException("No se pudo persistir la revocación JWT", e);
        }
    }

    /** Revoca un token de un solo uso. {@code false} si ya estaba revocado, aunque dos peticiones lleguen a la vez. */
    public boolean revokeOnce(String jti, long expirationMs) {
        if (jti == null || jti.isBlank() || expirationMs <= 0) return false;
        return Boolean.TRUE.equals(redisTemplate.opsForValue()
            .setIfAbsent(BLACKLIST_PREFIX + jti, "revoked", Duration.ofMillis(expirationMs)));
    }

    public boolean isJtiBlacklisted(String jti) {
        if (jti == null || jti.isBlank()) return true;
        try {
            return Boolean.TRUE.equals(redisTemplate.hasKey(BLACKLIST_PREFIX + jti));
        } catch (Exception e) {
            log.error("Error verificando revocación JWT: {}", e.getMessage());
            return true;
        }
    }

    /** Rechaza los tokens de una entrada, incluidos los que se renovaron a partir de ella. */
    public void revokeSession(String sessionId, Duration ttl) {
        if (sessionId == null || sessionId.isBlank()) return;
        redisTemplate.opsForValue().set(SESSION_PREFIX + sessionId, "revoked", ttl);
    }

    /** Rechaza los tokens de una cuenta emitidos hasta ese instante. */
    public void revokeUser(String userId, Instant until, Duration ttl) {
        redisTemplate.opsForValue().set(USER_PREFIX + userId, String.valueOf(until.getEpochSecond()), ttl);
    }

    public boolean isSessionRevoked(String sessionId, String userId, Instant issuedAt) {
        try {
            if (sessionId != null && Boolean.TRUE.equals(redisTemplate.hasKey(SESSION_PREFIX + sessionId))) return true;
            String until = redisTemplate.opsForValue().get(USER_PREFIX + userId);
            return until != null && issuedAt.getEpochSecond() <= Long.parseLong(until);
        } catch (Exception e) {
            log.error("Error verificando revocación de sesión: {}", e.getMessage());
            return true;
        }
    }

    public BlacklistStats getBlacklistStats() {
        try {
            long blacklistedTokens = redisTemplate.keys(BLACKLIST_PREFIX + "*")
                .stream().filter(redisTemplate::hasKey).count();
            long auditRecords = redisTemplate.keys(TOKEN_INFO_PREFIX + "*")
                .stream().filter(redisTemplate::hasKey).count();
            return new BlacklistStats(blacklistedTokens, auditRecords);
        } catch (Exception e) {
            log.error("Error obteniendo estadísticas de blacklist: {}", e.getMessage());
            return new BlacklistStats(0, 0);
        }
    }

    private String generateTokenHash(String token) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(token.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo calcular referencia de revocación", e);
        }
    }

    public static class BlacklistStats {
        private final long activeTokens;
        private final long auditRecords;

        public BlacklistStats(long activeTokens, long auditRecords) {
            this.activeTokens = activeTokens;
            this.auditRecords = auditRecords;
        }

        public long getActiveTokens() { return activeTokens; }
        public long getAuditRecords() { return auditRecords; }
    }
}
