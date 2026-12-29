package io.blocktics.auth.web;

import io.blocktics.auth.domain.User;
import jakarta.servlet.http.HttpSession;

import java.io.Serializable;
import java.util.UUID;

/**
 * Hasta dónde llegó la entrada al panel en una sesión, y de qué cuenta. Es un único atributo que se reemplaza entero:
 * si dos peticiones simultáneas mezclan la autenticación de una cuenta con el estado de otra, no coinciden y la sesión
 * no vale. Una sesión autenticada sin este dato tampoco vale (RULE-AUTH-003, RULE-USER-004).
 */
public record LoginStage(UUID userId, boolean mfaPending, boolean passwordChangeRequired) implements Serializable {

    private static final String ATTR = "BLOCKTICS_LOGIN_STAGE";

    public static LoginStage of(HttpSession session) {
        return session != null && session.getAttribute(ATTR) instanceof LoginStage stage ? stage : null;
    }

    public void saveIn(HttpSession session) {
        session.setAttribute(ATTR, this);
    }

    boolean belongsTo(User user) {
        return userId != null && userId.equals(user.getId());
    }

    LoginStage mfaDone() {
        return new LoginStage(userId, false, passwordChangeRequired);
    }

    public LoginStage passwordChanged() {
        return new LoginStage(userId, mfaPending, false);
    }
}
