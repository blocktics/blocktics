package io.blocktics.auth.service;

import io.blocktics.auth.controller.IntrospectionController;
import io.blocktics.auth.security.IntrospectionClientAuthorizer;
import io.jsonwebtoken.Claims;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integración de introspection con Redis real (Testcontainers). Se omite
 * automáticamente cuando Docker no está disponible.
 */
@Testcontainers(disabledWithoutDocker = true)
class IntrospectionRedisIntegrationTest {

    private static final DockerImageName REDIS_IMAGE = DockerImageName.parse("redis:8-alpine");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(REDIS_IMAGE)
        .withExposedPorts(6379)
        .withCommand("redis-server", "--appendonly", "no");

    private RedisTemplate<String, String> redisTemplate;

    @BeforeEach
    void setUp() {
        LettuceConnectionFactory factory = new LettuceConnectionFactory(
            new RedisStandaloneConfiguration(REDIS.getHost(), REDIS.getMappedPort(6379)), clientWithTimeout(5));
        factory.afterPropertiesSet();
        redisTemplate = new RedisTemplate<>();
        redisTemplate.setConnectionFactory(factory);
        redisTemplate.setKeySerializer(new StringRedisSerializer());
        redisTemplate.setValueSerializer(new StringRedisSerializer());
        redisTemplate.setHashKeySerializer(new StringRedisSerializer());
        redisTemplate.setHashValueSerializer(GenericJacksonJsonRedisSerializer.builder().build());
        redisTemplate.afterPropertiesSet();
        redisTemplate.getConnectionFactory().getConnection().serverCommands().flushAll();
    }

    @Test
    void shouldBlacklistJtiWithTtlAndReportRevoked() {
        TokenBlacklistService blacklist = new TokenBlacklistService(redisTemplate);

        blacklist.blacklistJti("jti-int-1", 60_000);

        assertThat(blacklist.isJtiBlacklisted("jti-int-1")).isTrue();
        Long ttl = redisTemplate.getExpire("jwt:blacklist:jti-int-1", TimeUnit.SECONDS);
        assertThat(ttl).isNotNull().isGreaterThan(0).isLessThanOrEqualTo(60);
        assertThat(blacklist.isJtiBlacklisted("jti-otro")).isFalse();
    }

    @Test
    void shouldEnforceRateLimitPerClientAndIp() {
        IntrospectionRateLimitService rateLimit = new IntrospectionRateLimitService(redisTemplate);

        for (int i = 0; i < 60; i++) {
            assertThat(rateLimit.isAllowed("client-int", "10.0.0.1"))
                .as("llamada %d dentro del límite", i + 1).isTrue();
        }

        assertThat(rateLimit.isAllowed("client-int", "10.0.0.1")).isFalse();
        assertThat(rateLimit.isAllowed("client-fresh", "10.0.0.2")).isTrue();
        assertThat(rateLimit.isAllowed("client-fresh", "10.0.0.1")).isFalse();
        assertThat(rateLimit.isAllowed("client-int", "10.0.0.3")).isFalse();
    }

    @Test
    void shouldReturn429FromControllerWhenRateLimitExceeded() throws Exception {
        JwtService jwt = mock(JwtService.class);
        SecurityAuditService audit = mock(SecurityAuditService.class);
        io.blocktics.auth.repository.UserRepository users = mock(io.blocktics.auth.repository.UserRepository.class);
        when(users.findById(org.mockito.ArgumentMatchers.any())).thenReturn(java.util.Optional.of(io.blocktics.auth.domain.User.builder().status(io.blocktics.auth.domain.User.UserStatus.ACTIVE).build()));
        when(jwt.matchesCredential(anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(true);
        IntrospectionController controller = new IntrospectionController(jwt,
            new IntrospectionClientAuthorizer("client-mvc", "secret-mvc"),
            new IntrospectionRateLimitService(redisTemplate), audit,
            users);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();
        String basic = "Basic " + java.util.Base64.getEncoder()
            .encodeToString("client-mvc:secret-mvc".getBytes());

        Claims claims = mock(Claims.class);
        when(claims.getId()).thenReturn(UUID.randomUUID().toString());
        when(claims.getIssuer()).thenReturn("https://auth.test");
        when(claims.getSubject()).thenReturn(UUID.randomUUID().toString());
        when(claims.getExpiration()).thenReturn(new Date(System.currentTimeMillis() + 60_000));
        when(claims.getIssuedAt()).thenReturn(new Date(System.currentTimeMillis() - 1_000));
        when(claims.get("aud")).thenReturn(List.of("external"));
        when(jwt.introspectAccessToken("jwt")).thenReturn(claims);

        for (int i = 0; i < 60; i++) {
            mvc.perform(post("/api/v1/auth/introspect").with(request -> {
                        request.setRemoteAddr("127.0.0.1");
                        return request;
                    }).header("Authorization", basic).contentType(APPLICATION_JSON)
                    .content("{\"token\":\"jwt\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));
        }

        mvc.perform(post("/api/v1/auth/introspect").with(request -> {
                    request.setRemoteAddr("127.0.0.1");
                    return request;
                }).header("Authorization", basic).contentType(APPLICATION_JSON)
                .content("{\"token\":\"jwt\"}"))
            .andExpect(status().isTooManyRequests());

        verify(jwt, times(60)).introspectAccessToken(anyString());
    }

    @Test
    void shouldFailClosedWhenRedisIsDown() {
        // Conexión a un puerto cerrado: ambos servicios devuelven fallo, sin excepción.
        LettuceConnectionFactory deadFactory = new LettuceConnectionFactory(
            new RedisStandaloneConfiguration("localhost", 1), clientWithTimeout(1));
        deadFactory.afterPropertiesSet();
        RedisTemplate<String, String> deadTemplate = new RedisTemplate<>();
        deadTemplate.setConnectionFactory(deadFactory);
        deadTemplate.setKeySerializer(new StringRedisSerializer());
        deadTemplate.setValueSerializer(new StringRedisSerializer());
        deadTemplate.afterPropertiesSet();

        TokenBlacklistService deadBlacklist = new TokenBlacklistService(deadTemplate);
        assertThatCode(() -> deadBlacklist.isJtiBlacklisted("jti-x")).doesNotThrowAnyException();
        assertThat(deadBlacklist.isJtiBlacklisted("jti-x")).isTrue();

        IntrospectionRateLimitService deadRateLimit = new IntrospectionRateLimitService(deadTemplate);
        assertThatCode(() -> deadRateLimit.isAllowed("client-x", "10.9.9.9")).doesNotThrowAnyException();
        assertThat(deadRateLimit.isAllowed("client-x", "10.9.9.9")).isFalse();
    }

    private static LettuceClientConfiguration clientWithTimeout(int seconds) {
        return LettuceClientConfiguration.builder().commandTimeout(Duration.ofSeconds(seconds)).build();
    }

}
