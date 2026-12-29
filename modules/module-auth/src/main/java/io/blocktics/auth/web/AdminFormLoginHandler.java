package io.blocktics.auth.web;

import io.blocktics.auth.domain.User;
import io.blocktics.auth.service.DefaultAccountPolicy;
import io.blocktics.auth.service.LoginAttemptService;
import io.blocktics.auth.service.MfaService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Manejadores del login por formulario del panel admin.
 *
 * <ul>
 *   <li>RULE-AUTH-002: registra intentos fallidos/exitosos en {@link LoginAttemptService}
 *       (el bloqueo se aplica en {@code CustomUserDetailsService} antes de comprobar la contraseña).</li>
 *   <li>RULE-AUTH-003: si el usuario tiene MFA activo, la sesión queda en estado
 *       "MFA pendiente" hasta verificar el código TOTP en {@code /login/mfa}
 *       (ver {@link MfaLoginFilter}).</li>
 *   <li>RULE-USER-004: con una contraseña publicada, la sesión solo permite cambiarla
 *       (ver {@link PasswordChangeFilter}).</li>
 * </ul>
 */
@Component
public class AdminFormLoginHandler implements AuthenticationSuccessHandler, AuthenticationFailureHandler {

    /** ADR-0057 fase 3: {@code /inicio} decide si va al panel o a las páginas privadas de su sitio. */
    static final String DEFAULT_TARGET = "/inicio";

    private final LoginAttemptService loginAttemptService;
    private final MfaService mfaService;
    private final DefaultAccountPolicy defaultAccountPolicy;

    public AdminFormLoginHandler(LoginAttemptService loginAttemptService, MfaService mfaService,
                                 DefaultAccountPolicy defaultAccountPolicy) {
        this.loginAttemptService = loginAttemptService;
        this.mfaService = mfaService;
        this.defaultAccountPolicy = defaultAccountPolicy;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        String ip = request.getRemoteAddr();
        String userAgent = request.getHeader("User-Agent");
        String loginName = request.getParameter("username");
        loginAttemptService.recordSuccessfulLogin(
                loginName != null ? loginName : authentication.getName(), ip, userAgent);

        if (authentication.getPrincipal() instanceof User user && user.getId() != null) {
            boolean mfaPending = mfaService.isMfaEnabled(user.getId());
            new LoginStage(user.getId(), mfaPending, defaultAccountPolicy.mustChangePassword(user))
                .saveIn(request.getSession());
            if (mfaPending) {
                response.sendRedirect(request.getContextPath() + "/login/mfa");
                return;
            }
        }
        response.sendRedirect(request.getContextPath() + DEFAULT_TARGET);
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException {
        String loginName = request.getParameter("username");
        // DaoAuthenticationProvider envuelve la LockedException del UserDetailsService
        // en InternalAuthenticationServiceException: revisar también la causa.
        if (exception instanceof LockedException || exception.getCause() instanceof LockedException) {
            response.sendRedirect(request.getContextPath() + "/login?locked");
            return;
        }
        if (loginName != null && !loginName.isBlank()) {
            loginAttemptService.recordFailedAttempt(loginName.trim(), request.getRemoteAddr(),
                    request.getHeader("User-Agent"));
        }
        response.sendRedirect(request.getContextPath() + "/login?error");
    }
}
