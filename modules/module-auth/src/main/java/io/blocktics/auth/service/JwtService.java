package io.blocktics.auth.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Base64;
import io.blocktics.auth.config.JwtConfig;
import io.blocktics.auth.config.SigningKeyStore;
import io.blocktics.auth.domain.User;
import io.blocktics.platform.api.UserContext;
import io.blocktics.platform.security.SidecarTokenIssuer;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.security.PublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Emisión y validación estricta de tokens externos RS256 y tokens efímeros para sidecars. */
@Service
public class JwtService implements SidecarTokenIssuer {
    public static final String ACCESS = "access";
    public static final String REFRESH = "refresh";
    public static final String SIDECAR = "sidecar";
    private static final String SESSION = "sid";
    private static final String CREDENTIAL = "credential";
    /** Tope antes de decodificar nada: igual al de las cabeceras de Tomcat, así que ningún Bearer válido lo supera. */
    static final int MAX_TOKEN_LENGTH = 8192;
    private final JwtConfig config;
    private final SigningKeyStore keyStore;
    private final TokenBlacklistService blacklist;
    private final Clock clock;

    @Autowired
    public JwtService(JwtConfig config, SigningKeyStore keyStore, TokenBlacklistService blacklist) {
        this(config, keyStore, blacklist, Clock.systemUTC());
    }

    public JwtService(JwtConfig config, SigningKeyStore keyStore, TokenBlacklistService blacklist, Clock clock) {
        this.config = config;
        this.keyStore = keyStore;
        this.blacklist = blacklist;
        this.clock = clock;
    }

    /** Los tokens de una misma entrada comparten {@code sessionId}, también al renovarlos: así se cierran juntos. */
    public String generateAccessToken(User user, String sessionId) {
        return generate(user, ACCESS, config.getAccessTtl().toMillis(), sessionId);
    }

    public String generateRefreshToken(User user, String sessionId) {
        return generate(user, REFRESH, config.getRefreshTtl().toMillis(), sessionId);
    }

    /** Cierra la entrada a la que pertenece un token emitido por la plataforma, aunque ese token ya haya vencido. */
    public void revokeSession(String issuedToken) {
        blacklist.revokeSession(TokenBlacklistService.claimOf(issuedToken, SESSION), config.getRefreshTtl());
    }

    /** Invalida todos los tokens emitidos hasta ahora para una cuenta. */
    public void revokeAllSessions(UUID userId) {
        blacklist.revokeUser(userId.toString(), clock.instant(), config.getRefreshTtl());
    }

    public String extractSessionId(String token) { return parse(token).get(SESSION, String.class); }

    public String generateAccessToken(User user) { return generateAccessToken(user, UUID.randomUUID().toString()); }
    public String generateRefreshToken(User user) { return generateRefreshToken(user, UUID.randomUUID().toString()); }

    /**
     * Emite un JWT RS256 efímero (30s–5m) para propagar identidad hacia un sidecar interno.
     * Usa {@code token_type = "sidecar"}, por lo que {@link #isTokenValid(String)} y
     * {@link #introspectAccessToken(String)} lo rechazan en las APIs propias de BlockTics.
     */
    @Override
    public String issue(UserContext user, String audience, Duration ttl) {
        if (user == null || user.id() == null || user.instanceId() == null) {
            throw new IllegalArgumentException("El usuario debe tener id e instanceId para emitir un JWT de sidecar");
        }
        Duration effectiveTtl = ttl == null ? DEFAULT_TTL : ttl;
        if (effectiveTtl.compareTo(MIN_TTL) < 0 || effectiveTtl.compareTo(MAX_TTL) > 0) {
            throw new IllegalArgumentException(
                "El TTL del JWT de sidecar debe estar entre " + MIN_TTL.toSeconds() + "s y " + MAX_TTL.toSeconds() + "s");
        }
        String effectiveAudience = (audience == null || audience.isBlank()) ? config.getAudience() : audience.trim();
        Instant now = clock.instant();
        Map<String, Object> claims = new HashMap<>();
        claims.put("userId", user.id().toString());
        if (user.username() != null && !user.username().isBlank()) {
            claims.put("username", user.username());
            claims.put("preferred_username", user.username());
            claims.put("name", user.username());
        }
        if (user.email() != null && !user.email().isBlank()) {
            claims.put("email", user.email());
        }
        claims.put("roles", user.roles() == null ? List.of() : user.roles().stream()
            .filter(Objects::nonNull)
            .sorted()
            .toList());
        claims.put("instanceId", user.instanceId().toString());
        claims.put("token_type", SIDECAR);
        return Jwts.builder()
            .header().keyId(keyStore.activeKid()).and()
            .claims(claims)
            .issuer(config.getIssuer())
            .audience().add(effectiveAudience).and()
            .subject(user.id().toString())
            .id(UUID.randomUUID().toString())
            .issuedAt(Date.from(now))
            .expiration(Date.from(now.plus(effectiveTtl)))
            .signWith(keyStore.activePrivateKey(), Jwts.SIG.RS256)
            .compact();
    }

    private String generate(User user, String type, long ttl, String sessionId) {
        if (user.getId() == null || user.getInstance() == null || user.getInstance().getId() == null) {
            throw new IllegalArgumentException("El usuario debe estar asociado a una instancia para emitir JWT");
        }
        Instant now = clock.instant();
        Map<String, Object> claims = new HashMap<>();
        claims.put("userId", user.getId().toString());
        claims.put("username", user.getUsername());
        claims.put("email", user.getEmail());
        claims.put("roles", user.getAuthorities().stream().map(a -> a.getAuthority()).toList());
        claims.put("instanceId", user.getInstance().getId().toString());
        claims.put("instanceDomain", user.getInstance().getDomain());
        claims.put("token_type", type);
        claims.put(SESSION, sessionId);
        claims.put(CREDENTIAL, credentialMark(user));
        return Jwts.builder()
            .header().keyId(keyStore.activeKid()).and()
            .claims(claims)
            .issuer(config.getIssuer())
            .audience().add(config.getAudience()).and()
            .subject(user.getId().toString())
            .id(UUID.randomUUID().toString())
            .issuedAt(Date.from(now))
            .expiration(Date.from(now.plusMillis(ttl)))
            .signWith(keyStore.activePrivateKey(), Jwts.SIG.RS256)
            .compact();
    }

    /** Valida únicamente tokens access aptos para Authorization Bearer. */
    public boolean isTokenValid(String token) { return validate(token, ACCESS); }
    public boolean isRefreshTokenValid(String token) { return validate(token, REFRESH); }

    /** Valida un access token para introspection sin exponer el JWT ni datos de perfil. */
    public Claims introspectAccessToken(String token) {
        Claims claims = parse(token);
        if (!ACCESS.equals(claims.get("token_type", String.class))) {
            throw new JwtException("Solo se pueden introspectar access tokens");
        }
        if (isRevoked(claims)) {
            throw new JwtException("JWT revocado o no verificable");
        }
        return claims;
    }

    private boolean validate(String token, String expectedType) {
        try {
            Claims claims = parse(token);
            if (!expectedType.equals(claims.get("token_type", String.class))) return false;
            return !isRevoked(claims);
        } catch (JwtException | IllegalArgumentException | ClassCastException e) {
            return false;
        }
    }

    /**
     * RULE-SESSION-005: ¿se emitió con la contraseña actual de la cuenta? Un token sin la marca (anterior a esta
     * comprobación) no vale.
     */
    public boolean matchesCredential(String token, User user) {
        return credentialMark(user).equals(parse(token).get(CREDENTIAL, String.class));
    }

    /** Cambia con la contraseña y no permite deducirla: es parte del SHA-256 de su hash. */
    private static String credentialMark(User user) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(String.valueOf(user.getPasswordHash()).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(Arrays.copyOf(digest, 12));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public String extractUsername(String token) { return extractAllClaims(token).get("username", String.class); }
    public Claims extractAllClaims(String token) { return parse(token); }
    public String extractJti(String token) { return parse(token).getId(); }
    public String extractInstanceId(String token) { return parse(token).get("instanceId", String.class); }
    public String extractSubject(String token) { return parse(token).getSubject(); }
    public String extractKid(String token) { return readKid(token); }

    private boolean isRevoked(Claims claims) {
        return blacklist.isJtiBlacklisted(claims.getId())
            || blacklist.isSessionRevoked(claims.get(SESSION, String.class), claims.getSubject(), claims.getIssuedAt().toInstant());
    }

    private Claims parse(String token) {
        if (token == null || token.isBlank()) throw new JwtException("JWT vacío");
        if (token.length() > MAX_TOKEN_LENGTH) throw new JwtException("JWT demasiado largo");
        String kid = readKid(token);
        PublicKey verificationKey = keyStore.publicKey(kid);
        Claims claims = Jwts.parser()
            .verifyWith(verificationKey)
            .requireIssuer(config.getIssuer())
            .requireAudience(config.getAudience())
            .clock(() -> Date.from(clock.instant()))
            .clockSkewSeconds(config.getClockSkewSeconds())
            .build().parseSignedClaims(token).getPayload();
        requireClaim(claims, Claims.ID);
        requireClaim(claims, "instanceId");
        requireClaim(claims, "token_type");
        requireClaim(claims, Claims.SUBJECT);
        requireClaim(claims, Claims.EXPIRATION);
        requireClaim(claims, Claims.ISSUED_AT);
        if (!ACCESS.equals(claims.get("token_type", String.class))
                && !REFRESH.equals(claims.get("token_type", String.class))) {
            throw new JwtException("Tipo JWT inválido");
        }
        return claims;
    }

    private static final tools.jackson.databind.json.JsonMapper HEADER_MAPPER = new tools.jackson.databind.json.JsonMapper();

    private String readKid(String token) {
        try {
            String encodedHeader = token.substring(0, token.indexOf('.'));
            String json = new String(io.jsonwebtoken.io.Decoders.BASE64URL.decode(encodedHeader), java.nio.charset.StandardCharsets.UTF_8);
            tools.jackson.databind.JsonNode header = HEADER_MAPPER.readTree(json);
            String kid = header.path("kid").asString(null);
            String alg = header.path("alg").asString(null);
            if (kid == null || kid.isBlank() || !"RS256".equals(alg)) throw new JwtException("Header JWT inválido");
            return kid;
        } catch (Exception e) {
            throw new JwtException("Header JWT inválido", e);
        }
    }

    private static void requireClaim(Claims claims, String name) {
        Object value = claims.get(name);
        if (value == null || (value instanceof String s && s.isBlank())) throw new JwtException("Claim JWT ausente: " + name);
    }

    public boolean isTokenExpired(String token) {
        try { return parse(token).getExpiration().before(Date.from(clock.instant())); }
        catch (RuntimeException e) { return true; }
    }

    public long getRemainingExpirationTime(String token) {
        try { return Math.max(0, parse(token).getExpiration().getTime() - clock.millis()); }
        catch (RuntimeException e) { return 0; }
    }
}
