package io.blocktics.auth.controller;

import io.blocktics.auth.security.IntrospectionClientAuthorizer;
import io.blocktics.auth.service.IntrospectionRateLimitService;
import io.blocktics.auth.service.JwtService;
import io.blocktics.auth.service.SecurityAuditService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class IntrospectionControllerTest {
    private JwtService jwtService;
    private IntrospectionRateLimitService rateLimit;
    private SecurityAuditService audit;
    private final io.blocktics.auth.repository.UserRepository users = mock(io.blocktics.auth.repository.UserRepository.class);
    private MockMvc mvc;
    private String basic;
    private LocalValidatorFactoryBean validator;

    @BeforeEach
    void setUp() {
        jwtService = mock(JwtService.class);
        rateLimit = mock(IntrospectionRateLimitService.class);
        audit = mock(SecurityAuditService.class);
        when(users.findById(org.mockito.ArgumentMatchers.any())).thenReturn(java.util.Optional.of(io.blocktics.auth.domain.User.builder().status(io.blocktics.auth.domain.User.UserStatus.ACTIVE).build()));
        when(jwtService.matchesCredential(anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(true);
        validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mvc = MockMvcBuilders.standaloneSetup(new IntrospectionController(jwtService,
                new IntrospectionClientAuthorizer("client-a", "secret-a"), rateLimit, audit, users))
            .setValidator(validator)
            .build();
        basic = "Basic " + java.util.Base64.getEncoder().encodeToString("client-a:secret-a".getBytes());
        when(rateLimit.isAllowed("client-a", "127.0.0.1")).thenReturn(true);
    }

    @Test
    void shouldReturnActiveWithoutPiiOrTenant() throws Exception {
        Claims claims = mock(Claims.class);
        UUID jti = UUID.randomUUID();
        when(claims.getId()).thenReturn(jti.toString());
        when(claims.getIssuer()).thenReturn("https://auth.test");
        when(claims.getSubject()).thenReturn(UUID.randomUUID().toString());
        when(claims.getExpiration()).thenReturn(new Date(System.currentTimeMillis() + 60_000));
        when(claims.getIssuedAt()).thenReturn(new Date(System.currentTimeMillis() - 1_000));
        when(claims.get("aud")).thenReturn(List.of("external"));
        when(jwtService.introspectAccessToken("jwt")).thenReturn(claims);
        when(jwtService.extractKid("jwt")).thenReturn("rsa-2026-01");

        mvc.perform(post("/api/v1/auth/introspect").with(request -> {
                    request.setRemoteAddr("127.0.0.1");
                    return request;
                }).header("Authorization", basic).contentType(APPLICATION_JSON)
                .content("{\"token\":\"jwt\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(true))
            .andExpect(jsonPath("$.token_type").value("Bearer"))
            .andExpect(jsonPath("$.instanceId").doesNotExist())
            .andExpect(jsonPath("$.email").doesNotExist())
            .andExpect(jsonPath("$.username").doesNotExist());
    }

    @Test
    void shouldReturnInactiveForInvalidOrRevokedToken() throws Exception {
        when(jwtService.introspectAccessToken(anyString())).thenThrow(new IllegalArgumentException("invalid"));

        mvc.perform(post("/api/v1/auth/introspect").with(request -> {
                    request.setRemoteAddr("127.0.0.1");
                    return request;
                }).header("Authorization", basic).contentType(APPLICATION_JSON)
                .content("{\"token\":\"revoked\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false))
            .andExpect(jsonPath("$.jti").doesNotExist());
    }

    @Test
    void shouldRejectUnauthorizedClientBeforeTokenProcessing() throws Exception {
        mvc.perform(post("/api/v1/auth/introspect").header("Authorization", "Basic bad")
                .contentType(APPLICATION_JSON).content("{\"token\":\"jwt\"}"))
            .andExpect(status().isUnauthorized());
        verifyNoInteractions(jwtService, rateLimit, audit);
    }

    @Test
    void shouldFailClosedWhenRateLimitStoreUnavailable() throws Exception {
        when(rateLimit.isAllowed("client-a", "127.0.0.1")).thenReturn(false);

        mvc.perform(post("/api/v1/auth/introspect").with(request -> {
                    request.setRemoteAddr("127.0.0.1");
                    return request;
                }).header("Authorization", basic).contentType(APPLICATION_JSON)
                .content("{\"token\":\"jwt\"}"))
            .andExpect(status().isTooManyRequests());
        verifyNoInteractions(jwtService);
    }

    @Test
    void shouldRejectClientControlledTenantFields() throws Exception {
        mvc.perform(post("/api/v1/auth/introspect").header("Authorization", basic)
                .contentType(APPLICATION_JSON)
                .content("{\"token\":\"jwt\",\"instanceId\":\"tenant-b\"}"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void shouldReturnInactiveForRevokedOrRefreshTokenWithoutLeakingCause() throws Exception {
        when(jwtService.introspectAccessToken(anyString())).thenThrow(new JwtException("token revocado"));

        mvc.perform(post("/api/v1/auth/introspect").with(request -> {
                    request.setRemoteAddr("127.0.0.1");
                    return request;
                }).header("Authorization", basic).contentType(APPLICATION_JSON)
                .content("{\"token\":\"revocado\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false))
            .andExpect(jsonPath("$.error").doesNotExist())
            .andExpect(jsonPath("$.message").doesNotExist())
            .andExpect(jsonPath("$.issuer").doesNotExist())
            .andExpect(jsonPath("$.jti").doesNotExist());
    }

    @Test
    void shouldFailClosedWhenRedisUnavailableDuringIntrospection() throws Exception {
        when(jwtService.introspectAccessToken(anyString()))
            .thenThrow(new RedisConnectionFailureException("redis down"));

        mvc.perform(post("/api/v1/auth/introspect").with(request -> {
                    request.setRemoteAddr("127.0.0.1");
                    return request;
                }).header("Authorization", basic).contentType(APPLICATION_JSON)
                .content("{\"token\":\"jwt\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void tokenIssuedBeforeAPasswordChangeIsInactive() throws Exception {
        Claims claims = activeClaims();
        when(jwtService.introspectAccessToken("jwt")).thenReturn(claims);
        when(jwtService.matchesCredential(anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(false);

        mvc.perform(post("/api/v1/auth/introspect").with(request -> {
                    request.setRemoteAddr("127.0.0.1");
                    return request;
                }).header("Authorization", basic).contentType(APPLICATION_JSON)
                .content("{\"token\":\"jwt\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void shouldIgnoreTenantFromQueryAndHeader() throws Exception {
        Claims claims = activeClaims();
        when(jwtService.introspectAccessToken("jwt")).thenReturn(claims);
        when(jwtService.extractKid("jwt")).thenReturn("rsa-2026-01");

        mvc.perform(post("/api/v1/auth/introspect?instanceId=tenant-b")
                .with(request -> {
                    request.setRemoteAddr("127.0.0.1");
                    return request;
                }).header("Authorization", basic)
                .header("X-Tenant-Id", "tenant-b")
                .contentType(APPLICATION_JSON)
                .content("{\"token\":\"jwt\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(true))
            .andExpect(jsonPath("$.instanceId").doesNotExist());
    }

    @Test
    void shouldRejectOversizedToken() throws Exception {
        String oversized = "x".repeat(5000);
        mvc.perform(post("/api/v1/auth/introspect").header("Authorization", basic)
                .contentType(APPLICATION_JSON)
                .content("{\"token\":\"" + oversized + "\"}"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectAnyExtraFieldInBody() throws Exception {
        mvc.perform(post("/api/v1/auth/introspect").header("Authorization", basic)
                .contentType(APPLICATION_JSON)
                .content("{\"token\":\"jwt\",\"scope\":\"read\"}"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectWrongClientCredentials() throws Exception {
        String wrongSecret = "Basic " + java.util.Base64.getEncoder()
            .encodeToString("client-a:wrong-secret".getBytes());
        mvc.perform(post("/api/v1/auth/introspect").header("Authorization", wrongSecret)
                .contentType(APPLICATION_JSON).content("{\"token\":\"jwt\"}"))
            .andExpect(status().isUnauthorized());
        verifyNoInteractions(jwtService, rateLimit, audit);
    }

    private Claims activeClaims() {
        Claims claims = mock(Claims.class);
        when(claims.getId()).thenReturn(UUID.randomUUID().toString());
        when(claims.getIssuer()).thenReturn("https://auth.test");
        when(claims.getSubject()).thenReturn(UUID.randomUUID().toString());
        when(claims.getExpiration()).thenReturn(new Date(System.currentTimeMillis() + 60_000));
        when(claims.getIssuedAt()).thenReturn(new Date(System.currentTimeMillis() - 1_000));
        when(claims.get("aud")).thenReturn(List.of("external"));
        return claims;
    }
}
