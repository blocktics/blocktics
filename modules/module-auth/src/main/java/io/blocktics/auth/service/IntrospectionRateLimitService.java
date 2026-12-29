package io.blocktics.auth.service;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

/** Rate limit fail-closed por cliente e IP para introspection. */
@Service
public class IntrospectionRateLimitService {
    private static final long LIMIT = 60;
    private static final Duration WINDOW = Duration.ofMinutes(1);
    private final RedisTemplate<String, String> redisTemplate;

    public IntrospectionRateLimitService(@Qualifier("redisTemplate") RedisTemplate<String, String> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public boolean isAllowed(String clientId, String ipAddress) {
        if (clientId == null || clientId.isBlank() || ipAddress == null || ipAddress.isBlank()) return false;
        try {
            return increment("ratelimit:introspect:client:" + clientId)
                    && increment("ratelimit:introspect:ip:" + ipAddress);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private boolean increment(String key) {
        Long count = redisTemplate.opsForValue().increment(key);
        if (count == null) return false;
        if (count == 1L) redisTemplate.expire(key, WINDOW);
        return count <= LIMIT;
    }
}
