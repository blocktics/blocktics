package io.blocktics.auth.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IntrospectionRateLimitServiceTest {
    private RedisTemplate<String, String> redis;
    private ValueOperations<String, String> ops;
    private IntrospectionRateLimitService service;

    @BeforeEach
    void setUp() {
        redis = mock(RedisTemplate.class);
        ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        service = new IntrospectionRateLimitService(redis);
    }

    @Test
    void shouldFailClosedWhenRedisUnavailable() {
        when(ops.increment(anyString())).thenThrow(new RedisConnectionFailureException("redis down"));
        assertThat(service.isAllowed("client-a", "1.2.3.4")).isFalse();
    }

    @Test
    void shouldRejectBlankClientOrIp() {
        assertThat(service.isAllowed(null, "1.2.3.4")).isFalse();
        assertThat(service.isAllowed("", "1.2.3.4")).isFalse();
        assertThat(service.isAllowed("client-a", null)).isFalse();
        assertThat(service.isAllowed("client-a", "  ")).isFalse();
    }

    @Test
    void shouldRejectWhenRedisReturnsNullCount() {
        when(ops.increment(anyString())).thenReturn(null);
        assertThat(service.isAllowed("client-a", "1.2.3.4")).isFalse();
    }

    @Test
    void shouldAllowUpToLimitAndRejectBeyond() {
        when(ops.increment("ratelimit:introspect:client:client-a")).thenReturn(60L);
        when(ops.increment("ratelimit:introspect:ip:1.2.3.4")).thenReturn(1L);
        assertThat(service.isAllowed("client-a", "1.2.3.4")).isTrue();

        when(ops.increment("ratelimit:introspect:client:client-a")).thenReturn(61L);
        assertThat(service.isAllowed("client-a", "1.2.3.4")).isFalse();
    }

    @Test
    void shouldSetExpirationOnFirstIncrement() {
        when(ops.increment(anyString())).thenReturn(1L);
        assertThat(service.isAllowed("client-a", "1.2.3.4")).isTrue();
        verify(redis, times(2)).expire(anyString(), eq(Duration.ofSeconds(60)));
    }
}
