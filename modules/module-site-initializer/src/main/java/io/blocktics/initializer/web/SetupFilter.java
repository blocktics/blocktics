package io.blocktics.initializer.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/**
 * Intercepta todas las peticiones y redirige a /setup mientras el
 * asistente esté disponible ({@link SetupWizardAccess}). Excluye rutas estáticas y la propia /setup.
 */
@Component
public class SetupFilter extends OncePerRequestFilter {

    private static final Set<String> EXCLUDED_PREFIXES = Set.of(
            "/setup", "/login", "/css", "/js", "/images", "/cms", "/extensions",
            "/favicon", "/actuator", "/error", "/.well-known", "/api/v1/auth"
    );

    private final SetupWizardAccess wizardAccess;

    public SetupFilter(SetupWizardAccess wizardAccess) {
        this.wizardAccess = wizardAccess;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain)
            throws ServletException, IOException {

        String path = request.getRequestURI();

        if (isExcluded(path)) {
            filterChain.doFilter(request, response);
            return;
        }

        if (wizardAccess.isAvailable()) {
            response.sendRedirect(request.getContextPath() + "/setup");
            return;
        }

        filterChain.doFilter(request, response);
    }

    private boolean isExcluded(String path) {
        return EXCLUDED_PREFIXES.stream().anyMatch(path::startsWith);
    }
}
