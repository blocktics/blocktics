package io.blocktics.auth.service;

import io.blocktics.auth.domain.PersonalApiToken;
import io.blocktics.auth.repository.PersonalApiTokenRepository;
import io.blocktics.auth.service.SecurityAuditService.SecurityEvent;
import io.blocktics.platform.security.ApiTokenFilters;
import io.blocktics.platform.security.ApiTokenScope;
import io.blocktics.platform.security.ApiTokenScopeContribution;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Tokens de API personales (RULE-AUTH-010): prefijo {@code btk_}, con alcances y vencimiento obligatorios. Se guarda
 * solo su hash SHA-256; el valor se muestra una vez, al crearlo.
 */
@Service
public class PersonalApiTokenService {

    public static final int DEFAULT_DAYS = 90;
    public static final int MAX_DAYS = 365;
    static final int MAX_ACTIVE = 20;
    private static final Duration LAST_USED_PRECISION = Duration.ofMinutes(1);

    private final PersonalApiTokenRepository repository;
    private final ObjectProvider<ApiTokenScopeContribution> contributions;
    private final SecurityAuditService auditService;
    private final SecureRandom secureRandom = new SecureRandom();

    public PersonalApiTokenService(PersonalApiTokenRepository repository,
                                   ObjectProvider<ApiTokenScopeContribution> contributions,
                                   SecurityAuditService auditService) {
        this.repository = repository;
        this.contributions = contributions;
        this.auditService = auditService;
    }

    /** Alcances declarados por los módulos instalados, por nombre. */
    public List<ApiTokenScope> availableScopes() {
        return contributions.stream()
            .flatMap(contribution -> contribution.scopes().stream())
            .sorted(Comparator.comparing(ApiTokenScope::name))
            .toList();
    }

    @Transactional
    public CreatedToken createToken(UUID instanceId, UUID userId, String name, Collection<String> scopes,
                                    Integer expiresInDays, String ip, String userAgent) {
        String label = name == null ? "" : name.strip();
        if (label.isEmpty() || label.length() > 120) {
            throw new IllegalArgumentException("Escribe un nombre de hasta 120 caracteres.");
        }
        int days = expiresInDays == null ? DEFAULT_DAYS : expiresInDays;
        if (days < 1 || days > MAX_DAYS) {
            throw new IllegalArgumentException("El token puede durar entre 1 y " + MAX_DAYS + " días.");
        }
        Set<String> requested = scopes == null ? Set.of() : new TreeSet<>(scopes);
        Set<String> known = availableScopes().stream().map(ApiTokenScope::name).collect(Collectors.toSet());
        if (requested.isEmpty() || !known.containsAll(requested)) {
            throw new IllegalArgumentException("Elige al menos un permiso de la lista.");
        }
        OffsetDateTime now = OffsetDateTime.now();
        if (repository.countByUserIdAndRevokedFalseAndExpiresAtAfter(userId, now) >= MAX_ACTIVE) {
            throw new IllegalArgumentException("Ya tienes " + MAX_ACTIVE + " tokens activos. Revoca alguno primero.");
        }

        byte[] randomBytes = new byte[32];
        secureRandom.nextBytes(randomBytes);
        String rawToken = ApiTokenFilters.TOKEN_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);

        PersonalApiToken entity = new PersonalApiToken();
        entity.setInstanceId(instanceId);
        entity.setUserId(userId);
        entity.setName(label);
        entity.setTokenPrefix(rawToken.substring(0, 12));
        entity.setTokenHash(sha256Hex(rawToken));
        entity.setScopes(String.join(" ", requested));
        entity.setExpiresAt(now.plusDays(days));
        PersonalApiToken saved = repository.save(entity);
        audit(SecurityEvent.API_TOKEN_CREATED, userId, ip, userAgent, saved.getTokenPrefix() + " " + saved.getScopes());
        return new CreatedToken(saved.getId(), saved.getName(), saved.getTokenPrefix(), saved.getScopes(), saved.getExpiresAt(), rawToken);
    }

    @Transactional(readOnly = true)
    public List<PersonalApiToken> listUserTokens(UUID instanceId, UUID userId) {
        return repository.findByInstanceIdAndUserIdOrderByCreatedAtDesc(instanceId, userId);
    }

    @Transactional
    public void revokeToken(UUID instanceId, UUID userId, UUID tokenId, String ip, String userAgent) {
        PersonalApiToken token = repository.findByIdAndInstanceIdAndUserId(tokenId, instanceId, userId)
                .orElseThrow(() -> new IllegalArgumentException("Ese token ya no existe."));
        if (token.isRevoked()) return;
        token.setRevoked(true);
        repository.save(token);
        audit(SecurityEvent.API_TOKEN_REVOKED, userId, ip, userAgent, token.getTokenPrefix());
    }

    /** Al recuperar una cuenta (contraseña puesta por un administrador o reactivación) no debe quedar ningún acceso previo. */
    @Transactional
    public void revokeAll(UUID userId, String reason) {
        if (repository.revokeAll(userId) > 0) audit(SecurityEvent.API_TOKEN_REVOKED, userId, null, null, reason);
    }

    /** El token si existe, no está revocado y no venció. No comprueba el estado del dueño ni los alcances. */
    @Transactional
    public Optional<PersonalApiToken> verify(String rawToken) {
        if (rawToken == null || !rawToken.startsWith(ApiTokenFilters.TOKEN_PREFIX)) return Optional.empty();
        OffsetDateTime now = OffsetDateTime.now();
        Optional<PersonalApiToken> found = repository.findByTokenHashAndRevokedFalse(sha256Hex(rawToken))
            .filter(token -> token.getExpiresAt() != null && token.getExpiresAt().isAfter(now));
        found.ifPresent(token -> repository.touch(token.getId(), now, now.minus(LAST_USED_PRECISION)));
        return found;
    }

    private void audit(SecurityEvent event, UUID userId, String ip, String userAgent, String reason) {
        auditService.logSecurityEvent(event, userId, ip, userAgent, Map.of("reason", reason));
    }

    static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 no disponible", ex);
        }
    }

    public record CreatedToken(
            UUID id, String name, String tokenPrefix, String scopes, OffsetDateTime expiresAt, String plainTextToken
    ) {
        /** Spring puede escribir la respuesta en el log con nivel DEBUG. */
        @Override
        public String toString() {
            return "CreatedToken[id=" + id + ", tokenPrefix=" + tokenPrefix + "]";
        }
    }
}
