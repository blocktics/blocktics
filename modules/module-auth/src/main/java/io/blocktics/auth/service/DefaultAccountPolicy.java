package io.blocktics.auth.service;

import io.blocktics.auth.domain.User;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** Cuándo se aplica RULE-USER-004 y qué cuentas deben cambiar su contraseña antes de usar la plataforma. */
@Component
public class DefaultAccountPolicy {

    private final PasswordEncoder passwordEncoder;
    private final boolean enabled;

    public DefaultAccountPolicy(PasswordEncoder passwordEncoder,
                                @Value("${blocktics.security.default-accounts.deactivate:true}") boolean deactivate,
                                @Value("${blocktics.bootstrap.seed-dev-data:false}") boolean seedDevData) {
        this.passwordEncoder = passwordEncoder;
        this.enabled = deactivate && !seedDevData;
    }

    boolean isEnabled() {
        return enabled;
    }

    boolean usesInitialCredential(User user) {
        return DefaultCredentials.isUsedBy(user, passwordEncoder);
    }

    /** La cuenta entró con una contraseña publicada en el repositorio. Solo cuesta un BCrypt para las cuentas base. */
    public boolean mustChangePassword(User user) {
        return enabled && DefaultCredentials.hasPublishedPassword(user, passwordEncoder);
    }
}
