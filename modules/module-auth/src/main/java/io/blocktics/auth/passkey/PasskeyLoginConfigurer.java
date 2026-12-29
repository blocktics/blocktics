package io.blocktics.auth.passkey;

import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.service.DefaultAccountPolicy;
import io.blocktics.auth.service.SecurityAuditService;
import io.blocktics.auth.service.AttemptLimiter;
import io.blocktics.auth.web.LoginStage;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.webauthn.authentication.PublicKeyCredentialRequestOptionsFilter;
import org.springframework.security.web.webauthn.authentication.WebAuthnAuthenticationFilter;
import org.springframework.security.web.webauthn.authentication.WebAuthnAuthenticationRequestToken;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Entrada con passkey en el panel (ADR-0062). Sustituye a {@code http.webAuthn()}, que autentica con otro tipo de
 * usuario, no mira si la cuenta está activa y no aplica la estrategia de sesión (RULE-SESSION-001).
 */
public class PasskeyLoginConfigurer extends AbstractHttpConfigurer<PasskeyLoginConfigurer, HttpSecurity> {

    static final String OPTIONS_PATH = "/webauthn/authenticate/options";
    static final String LOGIN_PATH = "/login/webauthn";
    private static final String VERIFIED_ATTR = "BLOCKTICS_PASSKEY_VERIFIED";
    /** Por paso (opciones y entrada) cada 15 minutos. */
    private static final int MAX_LOGINS_PER_IP = 30;
    private static final Duration RECENT = Duration.ofMinutes(5);

    private final Dependencies dependencies;

    public PasskeyLoginConfigurer(Dependencies dependencies) {
        this.dependencies = dependencies;
    }

    @Component
    public record Dependencies(PasskeyService service, AttemptLimiter limiter, SecurityAuditService auditService,
                               DefaultAccountPolicy defaultAccountPolicy) {}

    /** Entrada con passkey ya comprobada en esta sesión; sirve para confirmar el alta de otra. */
    record Verified(UUID userId, Instant at) implements Serializable {}

    public static boolean isRecent(HttpSession session, User user) {
        return session != null && session.getAttribute(VERIFIED_ATTR) instanceof Verified verified
            && verified.userId().equals(user.getId()) && verified.at().isAfter(Instant.now().minus(RECENT));
    }

    @Override
    public void configure(HttpSecurity http) {
        PasskeyService service = dependencies.service();
        if (!service.isEnabled()) return;

        WebAuthnAuthenticationFilter login = new WebAuthnAuthenticationFilter();
        login.setAuthenticationManager(token ->
            service.authenticate(((WebAuthnAuthenticationRequestToken) token).getWebAuthnRequest()));
        // La misma que el formulario: renueva el id de sesión y respeta el máximo de sesiones
        login.setSessionAuthenticationStrategy(http.getSharedObject(SessionAuthenticationStrategy.class));
        login.setAuthenticationSuccessHandler(this::onSuccess);
        login.setAuthenticationFailureHandler((request, response, exception) -> {
            // El motivo queda en la auditoría; el cliente recibe siempre la misma respuesta
            var failure = exception instanceof PasskeyService.LoginRejected rejected ? rejected : null;
            boolean cloned = failure != null && failure.reason() == PasskeyService.LoginRejected.Reason.COUNTER_WENT_BACK;
            dependencies.auditService().logSecurityEvent(cloned ? SecurityAuditService.SecurityEvent.SUSPICIOUS_ACTIVITY
                    : SecurityAuditService.SecurityEvent.LOGIN_FAILED, failure == null ? null : failure.userId(),
                request.getRemoteAddr(), request.getHeader("User-Agent"),
                Map.of("method", "PASSKEY", "reason", failure == null ? "UNREADABLE" : failure.reason().name()));
            json(response, HttpStatus.UNAUTHORIZED, "{\"authenticated\":false}");
        });
        http.addFilterBefore(new RateLimitFilter(dependencies.limiter()), UsernamePasswordAuthenticationFilter.class);
        http.addFilterBefore(login, UsernamePasswordAuthenticationFilter.class);
        http.addFilterBefore(new PublicKeyCredentialRequestOptionsFilter(service.operations()), AuthorizationFilter.class);
    }

    private void onSuccess(HttpServletRequest request, HttpServletResponse response, Authentication authentication)
            throws IOException {
        User user = (User) authentication.getPrincipal();
        HttpSession session = request.getSession();
        new LoginStage(user.getId(), false, dependencies.defaultAccountPolicy().mustChangePassword(user)).saveIn(session);
        session.setAttribute(VERIFIED_ATTR, new Verified(user.getId(), Instant.now()));
        dependencies.auditService().logSecurityEvent(SecurityAuditService.SecurityEvent.LOGIN_SUCCESS, user.getId(),
            request.getRemoteAddr(), request.getHeader("User-Agent"), Map.of("method", "PASSKEY"));
        json(response, HttpStatus.OK, "{\"authenticated\":true}");
    }

    private static void json(HttpServletResponse response, HttpStatus status, String body) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(body);
    }

    private static class RateLimitFilter extends OncePerRequestFilter {

        /** El mismo comparador que los filtros de Spring: una ruta codificada no evita el límite. */
        private static final RequestMatcher OPTIONS = PathPatternRequestMatcher.pathPattern(HttpMethod.POST, OPTIONS_PATH);
        private static final RequestMatcher LOGIN = PathPatternRequestMatcher.pathPattern(HttpMethod.POST, LOGIN_PATH);

        private final AttemptLimiter limiter;

        RateLimitFilter(AttemptLimiter limiter) {
            this.limiter = limiter;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            String step = OPTIONS.matches(request) ? "options" : LOGIN.matches(request) ? "login" : null;
            if (step != null
                    && !limiter.allow("ratelimit:passkey:" + step + ":" + request.getRemoteAddr(), MAX_LOGINS_PER_IP)) {
                json(response, HttpStatus.TOO_MANY_REQUESTS, "{\"authenticated\":false}");
                return;
            }
            chain.doFilter(request, response);
        }
    }
}
