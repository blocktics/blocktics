package io.blocktics.auth.service;

import io.blocktics.auth.config.JwtConfig;
import io.blocktics.auth.config.SigningKeyStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.security.PrivateKey;
import java.security.PublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Orquesta la rotación explícita de claves RSA sin exponer material privado.
 * Las operaciones deben invocarse desde una superficie administrativa protegida,
 * nunca desde un endpoint público.
 */
@Service
public class JwtKeyRotationService {
    private final SigningKeyStore keyStore;
    private final JwtConfig config;
    private final Clock clock;

    @Autowired
    public JwtKeyRotationService(SigningKeyStore keyStore, JwtConfig config) {
        this(keyStore, config, Clock.systemUTC());
    }

    public JwtKeyRotationService(SigningKeyStore keyStore, JwtConfig config, Clock clock) {
        this.keyStore = keyStore;
        this.config = config;
        this.clock = clock;
    }

    /** Prepara y publica la clave pública, sin cambiar la clave usada para firmar. */
    public void prepare(String kid, PrivateKey privateKey, PublicKey publicKey) {
        keyStore.prepare(kid, privateKey, publicKey);
    }

    /** Activa un kid preparado. La clave anterior permanece publicada y verificable. */
    public void activate(String kid) {
        keyStore.activate(kid);
    }

    /** Rollback normal: vuelve a una clave que conserva material privado seguro. */
    public void rollback(String previousKid) {
        keyStore.activate(previousKid);
    }

    /**
     * Retira una clave solo tras refresh TTL + clock skew + ventana de despliegue.
     * Una clave cargada solo como pública no se retira por esta ruta porque no hay
     * evidencia de cuándo terminó su ventana de transición.
     */
    public void retire(String kid) {
        if (keyStore.activeKid().equals(kid)) {
            throw new IllegalArgumentException("No se puede retirar el kid JWT activo");
        }
        Instant activated = keyStore.activatedAt(kid);
        if (activated == null) {
            throw new IllegalArgumentException("No se puede demostrar la ventana de retiro del kid JWT");
        }
        Duration window = config.getRefreshTtl()
            .plusSeconds(config.getClockSkewSeconds())
            .plus(config.getDeploymentWindow());
        if (clock.instant().isBefore(activated.plus(window))) {
            throw new IllegalArgumentException("La ventana de transición del kid JWT aún no terminó");
        }
        keyStore.retire(kid);
    }
}
