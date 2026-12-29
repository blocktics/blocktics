package io.blocktics.auth.security;

import io.blocktics.auth.domain.PersonalApiToken;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.service.PersonalApiTokenService;
import io.blocktics.platform.security.ApiTokenFilters;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

/** RULE-AUTH-010: valida el token y su dueño en las rutas que lo piden. */
@Component
public class PersonalApiTokenFilters implements ApiTokenFilters {

    private final PersonalApiTokenService tokens;
    private final UserRepository users;

    public PersonalApiTokenFilters(PersonalApiTokenService tokens, UserRepository users) {
        this.tokens = tokens;
        this.users = users;
    }

    @Override
    public Filter requiring(String scope) {
        return new ScopeFilter(scope);
    }

    /** No es un bean: Spring Boot lo registraría como filtro global. */
    private final class ScopeFilter extends OncePerRequestFilter {

        private final String scope;

        private ScopeFilter(String scope) {
            this.scope = scope;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            String raw = ApiTokenFilters.tokenOf(request);
            if (raw == null) {
                chain.doFilter(request, response);
                return;
            }
            Optional<PersonalApiToken> token = tokens.verify(raw);
            Optional<User> owner = token
                .flatMap(t -> users.findByIdAndInstanceId(t.getUserId(), t.getInstanceId()))
                .filter(user -> user.getStatus() == User.UserStatus.ACTIVE);
            if (owner.isEmpty()) {
                reject(response, HttpServletResponse.SC_UNAUTHORIZED, "invalid_token");
                return;
            }
            if (!token.get().hasScope(scope)) {
                reject(response, HttpServletResponse.SC_FORBIDDEN, "insufficient_scope");
                return;
            }
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(new ApiTokenAuthentication(owner.get(), scope));
            SecurityContextHolder.setContext(context);
            chain.doFilter(request, response);
        }
    }

    private static void reject(HttpServletResponse response, int status, String error) throws IOException {
        response.setStatus(status);
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"" + error + "\"");
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"" + error + "\"}");
    }
}
