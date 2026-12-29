package io.blocktics.auth.web;

import io.blocktics.auth.domain.User;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Bloquea el acceso a rutas protegidas mientras la sesión tenga el segundo factor pendiente
 * (RULE-AUTH-003). Solo deja pasar la pantalla de verificación, el logout y recursos estáticos.
 *
 * <p>No es un bean: se registra explícitamente en la cadena de seguridad del panel admin
 * para no aplicarse a {@code /api/**}.</p>
 */
public class MfaLoginFilter extends OncePerRequestFilter {

    private static final List<String> ALLOWED_PREFIXES = List.of(
            "/login/mfa", "/admin/logout", "/css/", "/js/", "/images/", "/favicon.ico", "/error"
    );

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        LoginStage stage = LoginStage.of(request.getSession(false));
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof User user && (stage == null || !stage.belongsTo(user))) {
            // La entrada de esta cuenta no se completó en esta sesión: la petición sigue como anónima
            SecurityContextHolder.setContext(SecurityContextHolder.createEmptyContext());
            chain.doFilter(request, response);
            return;
        }
        if (stage != null && stage.mfaPending()) {
            String path = request.getRequestURI().substring(request.getContextPath().length());
            if (ALLOWED_PREFIXES.stream().noneMatch(path::startsWith)) {
                response.sendRedirect(request.getContextPath() + "/login/mfa");
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
