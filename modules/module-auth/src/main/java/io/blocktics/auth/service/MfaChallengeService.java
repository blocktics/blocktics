package io.blocktics.auth.service;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/**
 * Reto que une los dos pasos del login por API (RULE-AUTH-004): se entrega al validar la contraseña y el segundo
 * factor lo exige. Vence a los 5 minutos y sirve para un solo inicio de sesión. En Redis solo queda su hash.
 */
@Service
public class MfaChallengeService {

    static final Duration TTL = Duration.ofMinutes(5);
    private static final String PREFIX = "mfa:challenge:";

    private final RedisTemplate<String, String> redisTemplate;
    private final SecureRandom random = new SecureRandom();

    public MfaChallengeService(@Qualifier("redisTemplate") RedisTemplate<String, String> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public String issue(UUID userId) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        redisTemplate.opsForValue().set(key(token), userId.toString(), TTL);
        return token;
    }

    /** Usuario que superó la contraseña. No gasta el reto: un código mal escrito se puede reintentar. */
    public Optional<UUID> findUser(String token) {
        if (token == null || token.isBlank()) return Optional.empty();
        return Optional.ofNullable(redisTemplate.opsForValue().get(key(token))).map(UUID::fromString);
    }

    /** Gasta el reto. {@code false} si ya se usó o venció. */
    public boolean consume(String token) {
        return redisTemplate.opsForValue().getAndDelete(key(token)) != null;
    }

    private static String key(String token) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return PREFIX + HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
