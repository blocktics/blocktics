package io.blocktics.auth.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Set;

/**
 * Mientras la cuenta conserve una contraseña publicada (RULE-USER-004), la sesión solo puede cambiarla o salir.
 *
 * <p>No es un bean: lo agrega {@code SecurityConfig} a la cadena del panel, después de {@link MfaLoginFilter}.</p>
 */
public class PasswordChangeFilter extends OncePerRequestFilter {

    private static final String PROFILE = "/admin/profile";
    private static final Set<String> ALLOWED_PATHS = Set.of(
        PROFILE, PROFILE + "/change-password", "/admin/logout", "/favicon.ico", "/error");
    private static final List<String> ALLOWED_PREFIXES = List.of("/login", "/css/", "/js/", "/images/");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        LoginStage stage = LoginStage.of(request.getSession(false));
        if (stage != null && stage.passwordChangeRequired()) {
            String path = request.getRequestURI().substring(request.getContextPath().length());
            if (!ALLOWED_PATHS.contains(path) && ALLOWED_PREFIXES.stream().noneMatch(path::startsWith)) {
                response.sendRedirect(request.getContextPath() + PROFILE);
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
