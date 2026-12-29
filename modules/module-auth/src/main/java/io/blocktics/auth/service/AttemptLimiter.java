package io.blocktics.auth.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** Cuenta intentos en Redis durante 15 minutos. Si Redis falla, rechaza el intento. */
@Component
public class AttemptLimiter {

    private static final Logger log = LoggerFactory.getLogger(AttemptLimiter.class);
    private static final Duration WINDOW = Duration.ofMinutes(15);

    private final RedisTemplate<String, String> redisTemplate;

    public AttemptLimiter(@Qualifier("redisTemplate") RedisTemplate<String, String> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public boolean allow(String key, int limit) {
        try {
            Long count = redisTemplate.opsForValue().increment(key);
            if (count == null) return false;
            // Sin caducidad si un fallo anterior cortó entre el incremento y el expire: se repara aquí
            Long ttl = redisTemplate.getExpire(key);
            if (ttl == null || ttl < 0) redisTemplate.expire(key, WINDOW);
            return count <= limit;
        } catch (RuntimeException e) {
            log.warn("Intento rechazado: no se pudo consultar el límite ({})", e.getClass().getSimpleName());
            return false;
        }
    }

    public void reset(String key) {
        redisTemplate.delete(key);
    }
}
