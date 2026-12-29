package io.blocktics.auth.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TokenBlacklistServiceTest {
    private RedisTemplate<String, String> redis;
    private ValueOperations<String, String> ops;
    private TokenBlacklistService service;

    @BeforeEach
    void setUp() {
        redis = mock(RedisTemplate.class);
        ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        service = new TokenBlacklistService(redis);
    }

    @Test
    void blacklistingASessionTokenAlsoRevokesItsJti() {
        String payload = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("{\"sub\":\"u1\",\"jti\":\"abc-123\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String jwt = "eyJhbGciOiJSUzI1NiJ9." + payload + ".firma";

        service.blacklistToken(jwt, 60_000);

        verify(ops).set(org.mockito.ArgumentMatchers.eq("jwt:blacklist:abc-123"), org.mockito.ArgumentMatchers.eq("revoked"),
            org.mockito.ArgumentMatchers.eq(Duration.ofMillis(60_000L)));
    }

    @Test
    void jtiIsReadOnlyFromJwtPayloads() {
        assertThat(TokenBlacklistService.jtiOf("no-es-jwt")).isNull();
        assertThat(TokenBlacklistService.jtiOf("a.%%%.c")).isNull();
        String sinJti = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("{\"sub\":\"u1\"}".getBytes());
        assertThat(TokenBlacklistService.jtiOf("h." + sinJti + ".s")).isNull();
    }

    @Test
    void shouldReportJtiAsBlacklistedWhenPresent() {
        when(redis.hasKey("jwt:blacklist:jti-1")).thenReturn(true);
        assertThat(service.isJtiBlacklisted("jti-1")).isTrue();
    }

    @Test
    void shouldReportJtiAsActiveWhenAbsent() {
        when(redis.hasKey("jwt:blacklist:jti-1")).thenReturn(false);
        assertThat(service.isJtiBlacklisted("jti-1")).isFalse();
    }

    @Test
    void shouldFailClosedWhenRedisUnavailableForJtiQuery() {
        when(redis.hasKey(anyString())).thenThrow(new RedisConnectionFailureException("redis down"));
        assertThat(service.isJtiBlacklisted("jti-1")).isTrue();
        assertThat(service.isTokenBlacklisted("jwt")).isTrue();
    }

    @Test
    void shouldTreatBlankJtiOrTokenAsRevoked() {
        assertThat(service.isJtiBlacklisted(null)).isTrue();
        assertThat(service.isJtiBlacklisted("")).isTrue();
        assertThat(service.isTokenBlacklisted(null)).isTrue();
        assertThat(service.isTokenBlacklisted(" ")).isTrue();
    }

    @Test
    void shouldPersistJtiBlacklistWithTtl() {
        service.blacklistJti("jti-1", 60_000);
        verify(ops).set("jwt:blacklist:jti-1", "revoked", Duration.ofMillis(60_000));
    }

    @Test
    void shouldIgnoreInvalidBlacklistJtiArguments() {
        service.blacklistJti(null, 60_000);
        service.blacklistJti("", 60_000);
        service.blacklistJti("jti-1", 0);
        verify(ops, never()).set(anyString(), anyString(), any(Duration.class));
    }
}
