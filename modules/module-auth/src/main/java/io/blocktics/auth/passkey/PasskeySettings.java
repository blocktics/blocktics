package io.blocktics.auth.passkey;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Dominio del panel en el que valen las passkeys (ADR-0062). Sin {@code rp-id} la función está apagada. Una
 * configuración incoherente impide arrancar: con un origen ajeno o sin cifrar se perdería la protección.
 */
@Component
public class PasskeySettings {

    private final String rpId;
    private final Set<String> origins;

    public PasskeySettings(@Value("${blocktics.security.passkeys.rp-id:}") String rpId,
                           @Value("${blocktics.security.passkeys.allowed-origins:}") String allowedOrigins) {
        this.rpId = rpId == null ? "" : rpId.trim().toLowerCase(Locale.ROOT);
        Set<String> configured = Arrays.stream((allowedOrigins == null ? "" : allowedOrigins).split(","))
            .map(origin -> origin.trim().toLowerCase(Locale.ROOT)).filter(origin -> !origin.isEmpty())
            .collect(Collectors.toUnmodifiableSet());
        this.origins = configured.isEmpty() && isEnabled() ? Set.of("https://" + this.rpId) : configured;
        if (isEnabled()) {
            if (!this.rpId.matches("[a-z0-9]([a-z0-9.-]*[a-z0-9])?")) {
                throw new IllegalStateException("blocktics.security.passkeys.rp-id debe ser solo un dominio: " + this.rpId);
            }
            this.origins.forEach(this::validate);
        }
    }

    private void validate(String origin) {
        URI uri;
        try {
            uri = URI.create(origin);
        } catch (IllegalArgumentException e) {
            throw invalid(origin);
        }
        String host = uri.getHost();
        boolean onlyOrigin = host != null
            && origin.equals(uri.getScheme() + "://" + host + (uri.getPort() < 0 ? "" : ":" + uri.getPort()));
        boolean secure = "https".equals(uri.getScheme()) || ("http".equals(uri.getScheme()) && "localhost".equals(host));
        if (!onlyOrigin || !secure || !belongs(host)) {
            throw invalid(origin);
        }
    }

    private IllegalStateException invalid(String origin) {
        return new IllegalStateException("blocktics.security.passkeys.allowed-origins no es válido: " + origin
            + ". Debe ser https://<" + rpId + " o un subdominio> sin ruta (http solo para localhost)");
    }

    private boolean belongs(String host) {
        return host.equals(rpId) || host.endsWith("." + rpId);
    }

    public final boolean isEnabled() {
        return !rpId.isEmpty();
    }

    /** ¿Se puede usar una passkey entrando por este dominio? */
    public boolean isAvailableAt(String host) {
        return isEnabled() && host != null
            && origins.stream().anyMatch(origin -> host.equalsIgnoreCase(URI.create(origin).getHost()));
    }

    String rpId() { return rpId; }

    Set<String> origins() { return origins; }
}
