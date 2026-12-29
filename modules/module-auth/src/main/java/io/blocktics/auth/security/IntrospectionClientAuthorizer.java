package io.blocktics.auth.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

/** Autoriza clientes confidenciales de introspection mediante HTTP Basic. */
@Component
public class IntrospectionClientAuthorizer {
    private final String clientId;
    private final String clientSecret;

    public IntrospectionClientAuthorizer(
            @Value("${jwt.introspection.client-id:}") String clientId,
            @Value("${jwt.introspection.client-secret:}") String clientSecret) {
        this.clientId = clientId == null ? "" : clientId;
        this.clientSecret = clientSecret == null ? "" : clientSecret;
    }

    public boolean authorize(String authorization) {
        if (clientId.isBlank() || clientSecret.isBlank() || authorization == null
                || !authorization.startsWith("Basic ")) {
            return false;
        }
        try {
            String decoded = new String(Base64.getDecoder().decode(authorization.substring(6)), StandardCharsets.UTF_8);
            int separator = decoded.indexOf(':');
            if (separator <= 0) return false;
            return constantTimeEquals(clientId, decoded.substring(0, separator))
                    && constantTimeEquals(clientSecret, decoded.substring(separator + 1));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private boolean constantTimeEquals(String expected, String actual) {
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8));
    }
}
