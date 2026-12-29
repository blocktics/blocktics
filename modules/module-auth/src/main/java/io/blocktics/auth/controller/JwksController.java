package io.blocktics.auth.controller;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.blocktics.auth.config.SigningKeyStore;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.MessageDigest;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

/**
 * Publica el conjunto mínimo de claves RSA para verificación externa de JWT.
 * El rate limiting IP transversal para endpoints públicos aún no existe en el
 * runtime; el endpoint no acepta input, publica una respuesta pequeña y usa
 * caché corto como mitigación hasta P0-SEC-04.
 */
@RestController
public class JwksController {

    private final SigningKeyStore keyStore;

    public JwksController(SigningKeyStore keyStore) {
        this.keyStore = keyStore;
    }

    @GetMapping("/.well-known/jwks.json")
    public ResponseEntity<JwkSet> getJwks(HttpServletRequest request) {
        List<Jwk> keys = keyStore.publicKeys().entrySet().stream()
            .map(entry -> toJwk(entry.getKey(), entry.getValue()))
            .toList();
        String etag = calculateEtag(keys);
        if (matchesEtag(request.getHeader("If-None-Match"), etag)) {
            return ResponseEntity.status(304)
                .eTag(etag)
                .header("Cache-Control", "public, max-age=300, must-revalidate")
                .header("Vary", "Accept-Encoding")
                .build();
        }
        return ResponseEntity.ok()
            .eTag(etag)
            .header("Cache-Control", "public, max-age=300, must-revalidate")
            .header("Vary", "Accept-Encoding")
            .body(new JwkSet(keys));
    }

    private Jwk toJwk(String kid, java.security.PublicKey publicKey) {
        if (!(publicKey instanceof RSAPublicKey rsa)) {
            throw new IllegalStateException("El almacén JWT contiene una clave pública no RSA");
        }
        return new Jwk("RSA", kid, "RS256", "sig",
            encodeUnsigned(rsa.getModulus().toByteArray()),
            encodeUnsigned(rsa.getPublicExponent().toByteArray()));
    }

    private String calculateEtag(List<Jwk> keys) {
        String canonical = keys.stream()
            .map(key -> String.join("|", key.kty(), key.kid(), key.alg(), key.use(), key.n(), key.e()))
            .reduce((left, right) -> left + "\n" + right)
            .orElse("");
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(canonical.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return '"' + Base64.getUrlEncoder().withoutPadding().encodeToString(digest) + '"';
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }

    private boolean matchesEtag(String ifNoneMatch, String etag) {
        if (ifNoneMatch == null || ifNoneMatch.isBlank()) return false;
        return List.of(ifNoneMatch.split(",")).stream()
            .map(String::trim)
            .anyMatch(value -> "*".equals(value) || value.equals(etag) || value.equals("W/" + etag));
    }

    private String encodeUnsigned(byte[] value) {
        int offset = value.length > 1 && value[0] == 0 ? 1 : 0;
        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString(Arrays.copyOfRange(value, offset, value.length));
    }

    public record Jwk(
        String kty,
        String kid,
        String alg,
        String use,
        String n,
        String e) { }

    public record JwkSet(@JsonProperty("keys") List<Jwk> keys) { }
}
