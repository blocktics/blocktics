package io.blocktics.auth.security;

import io.blocktics.auth.domain.User;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;

/** Petición hecha con un token de API: identifica a su dueño, pero solo lleva el alcance que exigió la ruta. */
public class ApiTokenAuthentication extends AbstractAuthenticationToken {

    private final transient User user;

    public ApiTokenAuthentication(User user, String scope) {
        super(List.of(new SimpleGrantedAuthority("SCOPE_" + scope)));
        this.user = user;
        setAuthenticated(true);
    }

    @Override
    public Object getPrincipal() {
        return user;
    }

    @Override
    public Object getCredentials() {
        return null;
    }
}
