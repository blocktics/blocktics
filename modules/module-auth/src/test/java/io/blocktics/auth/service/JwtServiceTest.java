package io.blocktics.auth.service;

import io.blocktics.auth.config.JwtConfig;
import io.blocktics.auth.config.SigningKeyStore;
import io.blocktics.auth.domain.Instance;
import io.blocktics.auth.domain.User;
import io.blocktics.platform.api.UserContext;
import io.blocktics.platform.security.SidecarTokenIssuer;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class JwtServiceTest {
    private TokenBlacklistService blacklist;
    private JwtService service;
    private User user;
    private SigningKeyStore store;
    private KeyPair pair;
    private JwtConfig config;

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        pair = generator.generateKeyPair();
        config = new JwtConfig();
        config.setIssuer("https://auth.test");
        config.setAudience("blocktics-api");
        config.setActiveKid("test-2026-01");
        config.setAccessTtl(Duration.ofMinutes(5));
        config.setRefreshTtl(Duration.ofDays(1));
        store = new SigningKeyStore(config, "", "",
            Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()),
            Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()));
        blacklist = mock(TokenBlacklistService.class);
        service = new JwtService(config, store, blacklist);
        Instance instance = Instance.builder().id(UUID.randomUUID()).domain("test").build();
        user = User.builder().id(UUID.randomUUID()).username("ana").email("ana@example.com")
            .passwordHash("hash").status(User.UserStatus.ACTIVE).instance(instance).build();
        when(blacklist.isJtiBlacklisted(anyString())).thenReturn(false);
    }

    @Test
    void shouldGenerateAndValidateRs256AccessWithKid() {
        String token = service.generateAccessToken(user);
        assertThat(service.isTokenValid(token)).isTrue();
        var parsed = Jwts.parser().verifyWith(store.publicKey("test-2026-01")).build().parseSignedClaims(token);
        assertThat(parsed.getHeader().getAlgorithm()).isEqualTo("RS256");
        assertThat(parsed.getHeader().getKeyId()).isEqualTo("test-2026-01");
        assertThat(service.extractAllClaims(token).get("token_type", String.class)).isEqualTo("access");
        verify(blacklist).isJtiBlacklisted(service.extractAllClaims(token).getId());
    }

    @Test
    void shouldValidateRefreshOnlyWithRefreshValidator() {
        String token = service.generateRefreshToken(user);
        assertThat(service.isRefreshTokenValid(token)).isTrue();
        assertThat(service.isTokenValid(token)).isFalse();
    }

    @Test
    void shouldRejectTamperedTokenAndMalformedToken() {
        String token = service.generateAccessToken(user);
        assertThat(service.isTokenValid(token + "tampered")).isFalse();
        assertThat(service.getRemainingExpirationTime("not-a-jwt")).isZero();
    }

    @Test
    void shouldRejectHs256NoneAndUnknownKid() {
        Map<String, Object> claims = requiredClaims("access", user.getInstance().getId().toString());
        String hs = Jwts.builder().claims(claims).subject(user.getId().toString())
            .issuer(config.getIssuer()).audience().add(config.getAudience()).and()
            .id(UUID.randomUUID().toString()).issuedAt(new Date()).expiration(new Date(System.currentTimeMillis() + 60_000))
            .signWith(io.jsonwebtoken.security.Keys.hmacShaKeyFor("a-secure-hmac-key-that-is-long-enough-123456".getBytes()))
            .compact();
        String unknownKid = Jwts.builder().header().keyId("unknown").and().claims(claims)
            .subject(user.getId().toString()).issuer(config.getIssuer()).audience().add(config.getAudience()).and()
            .id(UUID.randomUUID().toString()).issuedAt(new Date()).expiration(new Date(System.currentTimeMillis() + 60_000))
            .signWith(pair.getPrivate(), io.jsonwebtoken.Jwts.SIG.RS256).compact();
        assertThat(service.isTokenValid(hs)).isFalse();
        assertThat(service.isTokenValid("eyJhbGciOiJub25lIn0.eyJzdWIiOiJ4In0.")).isFalse();
        assertThat(service.isTokenValid(unknownKid)).isFalse();
    }

    /** CVE-2026-142242: JJWT descomprime sin límite los JWE; aquí no debe llegar a descifrarse ninguno. */
    @Test
    void shouldRejectEncryptedTokens() {
        String jwe = Jwts.builder().header().keyId("test-2026-01").and()
            .claims(requiredClaims("refresh", user.getInstance().getId().toString()))
            .subject(user.getId().toString()).issuer(config.getIssuer()).audience().add(config.getAudience()).and()
            .id(UUID.randomUUID().toString()).issuedAt(new Date()).expiration(new Date(System.currentTimeMillis() + 60_000))
            .compressWith(Jwts.ZIP.DEF)
            .encryptWith(pair.getPublic(), Jwts.KEY.RSA_OAEP_256, Jwts.ENC.A256GCM).compact();
        // Con alg RS256 en la cabecera supera la comprobación previa y llega a JJWT
        String header = "{\"kid\":\"test-2026-01\",\"alg\":\"RS256\",\"enc\":\"A256GCM\",\"zip\":\"DEF\"}";
        String disguised = Base64.getUrlEncoder().withoutPadding().encodeToString(header.getBytes())
            + jwe.substring(jwe.indexOf('.'));
        assertThat(disguised.split("\\.")).hasSize(5);

        for (String token : List.of(jwe, disguised)) {
            assertThat(service.isTokenValid(token)).isFalse();
            assertThat(service.isRefreshTokenValid(token)).isFalse();
            assertThatThrownBy(() -> service.introspectAccessToken(token))
                .isInstanceOf(io.jsonwebtoken.JwtException.class);
        }
    }

    @Test
    void shouldRejectOversizedTokensEvenWithValidSignature() {
        user.setUsername("a".repeat(1000));
        assertThat(service.isRefreshTokenValid(service.generateRefreshToken(user))).isTrue();

        user.setUsername("a".repeat(JwtService.MAX_TOKEN_LENGTH));
        String oversized = service.generateRefreshToken(user);
        assertThat(service.isRefreshTokenValid(oversized)).isFalse();
        assertThatThrownBy(() -> service.extractAllClaims(oversized)).hasMessage("JWT demasiado largo");
    }

    @Test
    void shouldRejectInvalidIssuerAudienceAndMissingRequiredClaims() {
        Map<String, Object> claims = requiredClaims("access", user.getInstance().getId().toString());
        String invalid = Jwts.builder().claims(claims).subject(user.getId().toString())
            .issuer("wrong").audience().add(config.getAudience()).and().id(UUID.randomUUID().toString())
            .issuedAt(new Date()).expiration(new Date(System.currentTimeMillis() + 60_000))
            .signWith(pair.getPrivate(), io.jsonwebtoken.Jwts.SIG.RS256).compact();
        Map<String, Object> missing = new HashMap<>(claims);
        missing.remove("instanceId");
        String withoutTenant = Jwts.builder().claims(missing).subject(user.getId().toString())
            .issuer(config.getIssuer()).audience().add(config.getAudience()).and().id(UUID.randomUUID().toString())
            .issuedAt(new Date()).expiration(new Date(System.currentTimeMillis() + 60_000))
            .signWith(pair.getPrivate(), io.jsonwebtoken.Jwts.SIG.RS256).compact();
        assertThat(service.isTokenValid(invalid)).isFalse();
        assertThat(service.isTokenValid(withoutTenant)).isFalse();
    }

    private Map<String, Object> requiredClaims(String type, String instanceId) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("instanceId", instanceId);
        claims.put("token_type", type);
        return claims;
    }

    @Test
    void shouldRejectRevokedJti() {
        String token = service.generateAccessToken(user);
        when(blacklist.isJtiBlacklisted(service.extractAllClaims(token).getId())).thenReturn(true);
        assertThat(service.isTokenValid(token)).isFalse();
    }

    @Test
    void shouldIntrospectOnlyNonRevokedAccessTokens() {
        String access = service.generateAccessToken(user);
        assertThat(service.introspectAccessToken(access).get("token_type", String.class)).isEqualTo("access");

        String refresh = service.generateRefreshToken(user);
        assertThatThrownBy(() -> service.introspectAccessToken(refresh))
            .isInstanceOf(RuntimeException.class);
    }

    @Test
    void shouldRejectAlgNoneHs256AndUnknownKidDuringIntrospection() {
        Map<String, Object> claims = requiredClaims("access", user.getInstance().getId().toString());
        String hs = Jwts.builder().claims(claims).subject(user.getId().toString())
            .issuer(config.getIssuer()).audience().add(config.getAudience()).and()
            .id(UUID.randomUUID().toString()).issuedAt(new Date()).expiration(new Date(System.currentTimeMillis() + 60_000))
            .signWith(io.jsonwebtoken.security.Keys.hmacShaKeyFor("a-secure-hmac-key-that-is-long-enough-123456".getBytes()))
            .compact();
        String unknownKid = Jwts.builder().header().keyId("unknown").and().claims(claims)
            .subject(user.getId().toString()).issuer(config.getIssuer()).audience().add(config.getAudience()).and()
            .id(UUID.randomUUID().toString()).issuedAt(new Date()).expiration(new Date(System.currentTimeMillis() + 60_000))
            .signWith(pair.getPrivate(), io.jsonwebtoken.Jwts.SIG.RS256).compact();

        assertThatThrownBy(() -> service.introspectAccessToken(hs)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> service.introspectAccessToken("eyJhbGciOiJub25lIn0.eyJzdWIiOiJ4In0."))
            .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> service.introspectAccessToken(unknownKid)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void shouldRejectInvalidIssuerAndAudienceDuringIntrospection() {
        Map<String, Object> claims = requiredClaims("access", user.getInstance().getId().toString());
        String badIssuer = Jwts.builder().header().keyId(config.getActiveKid()).and().claims(claims)
            .subject(user.getId().toString()).issuer("https://evil.test").audience().add(config.getAudience()).and()
            .id(UUID.randomUUID().toString()).issuedAt(new Date()).expiration(new Date(System.currentTimeMillis() + 60_000))
            .signWith(pair.getPrivate(), io.jsonwebtoken.Jwts.SIG.RS256).compact();
        String badAudience = Jwts.builder().header().keyId(config.getActiveKid()).and().claims(claims)
            .subject(user.getId().toString()).issuer(config.getIssuer()).audience().add("otra-api").and()
            .id(UUID.randomUUID().toString()).issuedAt(new Date()).expiration(new Date(System.currentTimeMillis() + 60_000))
            .signWith(pair.getPrivate(), io.jsonwebtoken.Jwts.SIG.RS256).compact();

        assertThatThrownBy(() -> service.introspectAccessToken(badIssuer)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> service.introspectAccessToken(badAudience)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void shouldRejectWhenClockSkewIsExceeded() {
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        MutableClock clock = new MutableClock(start);
        JwtService clockedService = new JwtService(config, store, blacklist, clock);
        String token = clockedService.generateAccessToken(user);

        // Dentro del margen de skew tras expirar: todavía aceptado.
        clock.set(start.plus(config.getAccessTtl()).plus(Duration.ofSeconds(config.getClockSkewSeconds())));
        assertThat(clockedService.isTokenValid(token)).isTrue();

        // Rebasado el margen: rechazado en validación e introspection.
        clock.set(start.plus(config.getAccessTtl()).plus(Duration.ofSeconds(config.getClockSkewSeconds() + 1)));
        assertThat(clockedService.isTokenValid(token)).isFalse();
        assertThatThrownBy(() -> clockedService.introspectAccessToken(token)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void shouldRejectNotBeforeInTheFutureBeyondClockSkew() {
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        MutableClock clock = new MutableClock(start);
        JwtService clockedService = new JwtService(config, store, blacklist, clock);

        Map<String, Object> claims = requiredClaims("access", user.getInstance().getId().toString());
        String nbfToken = Jwts.builder().header().keyId(config.getActiveKid()).and().claims(claims)
            .subject(user.getId().toString()).issuer(config.getIssuer()).audience().add(config.getAudience()).and()
            .id(UUID.randomUUID().toString())
            .issuedAt(Date.from(start))
            .expiration(Date.from(start.plus(config.getAccessTtl())))
            .notBefore(Date.from(start.plus(Duration.ofSeconds(config.getClockSkewSeconds() + 1))))
            .signWith(pair.getPrivate(), io.jsonwebtoken.Jwts.SIG.RS256).compact();

        // El verificador está en el momento de emisión; el nbf queda más allá del skew.
        assertThat(clockedService.isTokenValid(nbfToken)).isFalse();
        assertThatThrownBy(() -> clockedService.introspectAccessToken(nbfToken)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void shouldRejectRevokedJtiDuringIntrospection() {
        String token = service.generateAccessToken(user);
        when(blacklist.isJtiBlacklisted(service.extractAllClaims(token).getId())).thenReturn(true);
        assertThatThrownBy(() -> service.introspectAccessToken(token)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void shouldFailClosedWhenBlacklistReportsRevoked() {
        String token = service.generateAccessToken(user);
        // TokenBlacklistService es fail-closed: ante Redis caído devuelve true (no verificable).
        when(blacklist.isJtiBlacklisted(anyString())).thenReturn(true);

        assertThat(service.isTokenValid(token)).isFalse();
        assertThatThrownBy(() -> service.introspectAccessToken(token)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void shouldIssueShortLivedRs256SidecarTokenRejectedByCoreValidators() {
        UUID userId = UUID.randomUUID();
        UUID instanceId = UUID.randomUUID();
        UserContext ctx = new UserContext(userId, "carlos", "carlos@example.com", Set.of("USER", "PLAYER"), instanceId, null);

        Instant start = Instant.parse("2026-12-18T12:00:00Z");
        JwtService clockedService = new JwtService(config, store, blacklist, new MutableClock(start));

        String token = clockedService.issue(ctx, "demo-game-engine", Duration.ofMinutes(3));
        var parsed = Jwts.parser()
            .clock(() -> Date.from(start))
            .verifyWith(store.publicKey("test-2026-01"))
            .build()
            .parseSignedClaims(token);
        var claims = parsed.getPayload();

        assertThat(parsed.getHeader().getAlgorithm()).isEqualTo("RS256");
        assertThat(parsed.getHeader().getKeyId()).isEqualTo("test-2026-01");
        assertThat(claims.getIssuer()).isEqualTo(config.getIssuer());
        assertThat(claims.getAudience()).containsExactly("demo-game-engine");
        assertThat(claims.getSubject()).isEqualTo(userId.toString());
        assertThat(claims.get("userId", String.class)).isEqualTo(userId.toString());
        assertThat(claims.get("username", String.class)).isEqualTo("carlos");
        assertThat(claims.get("preferred_username", String.class)).isEqualTo("carlos");
        assertThat(claims.get("name", String.class)).isEqualTo("carlos");
        assertThat(claims.get("email", String.class)).isEqualTo("carlos@example.com");
        assertThat(claims.get("instanceId", String.class)).isEqualTo(instanceId.toString());
        assertThat(claims.get("roles", List.class)).containsExactly("PLAYER", "USER");
        assertThat(claims.get("token_type", String.class)).isEqualTo(JwtService.SIDECAR);
        assertThat(claims.getId()).isNotBlank();
        assertThat(claims.getExpiration().toInstant()).isEqualTo(start.plus(Duration.ofMinutes(3)));

        // Un token de sidecar jamás sirve como access o refresh token de BlockTics
        assertThat(clockedService.isTokenValid(token)).isFalse();
        assertThat(clockedService.isRefreshTokenValid(token)).isFalse();
        assertThatThrownBy(() -> clockedService.introspectAccessToken(token))
            .isInstanceOf(RuntimeException.class);
    }

    @Test
    void shouldFallbackAudienceAndDefaultTtlAndEnforceSidecarConstraints() {
        UUID userId = UUID.randomUUID();
        UUID instanceId = UUID.randomUUID();
        UserContext minimal = new UserContext(userId, "  ", null, Set.of(), instanceId, null);

        Instant start = Instant.parse("2026-12-18T12:00:00Z");
        JwtService clockedService = new JwtService(config, store, blacklist, new MutableClock(start));

        String token = clockedService.issue(minimal, "  ");
        var claims = Jwts.parser()
            .clock(() -> Date.from(start))
            .verifyWith(store.publicKey("test-2026-01"))
            .build()
            .parseSignedClaims(token)
            .getPayload();

        assertThat(claims.getAudience()).containsExactly(config.getAudience());
        assertThat(claims.getExpiration().toInstant()).isEqualTo(start.plus(SidecarTokenIssuer.DEFAULT_TTL));
        assertThat(claims.containsKey("email")).isFalse();
        assertThat(claims.containsKey("name")).isFalse();
        assertThat(claims.containsKey("preferred_username")).isFalse();

        assertThatThrownBy(() -> clockedService.issue(minimal, "", Duration.ofSeconds(10)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> clockedService.issue(minimal, "", Duration.ofMinutes(6)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> clockedService.issue(new UserContext(null, "a", "a@b.com", Set.of(), instanceId, null), ""))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> clockedService.issue(new UserContext(userId, "a", "a@b.com", Set.of(), null, null), ""))
            .isInstanceOf(IllegalArgumentException.class);
    }

    /** Reloj mutable para simular expiración y clock skew sin esperas reales. */
    private static final class MutableClock extends Clock {
        private volatile Instant instant;

        MutableClock(Instant instant) { this.instant = instant; }

        void set(Instant instant) { this.instant = instant; }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return instant; }
    }
}
