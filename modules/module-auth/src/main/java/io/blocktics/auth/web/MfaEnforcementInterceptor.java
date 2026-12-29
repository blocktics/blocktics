package io.blocktics.auth.web;

import io.blocktics.auth.domain.User;
import io.blocktics.auth.service.MfaService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Set;

/**
 * Redirige a /admin/mfa si un ADMIN o SUPER_ADMIN no tiene MFA configurado.
 * RULE-AUTH-003: MFA requerido para roles ADMIN y SUPER_ADMIN sin grace period.
 *
 * Controlado por el flag enforced. Cuando enforced=false (desarrollo) el interceptor
 * pasa de largo sin verificar MFA — útil para no bloquear el primer login en dev.
 */
public class MfaEnforcementInterceptor implements HandlerInterceptor {

    private static final Set<String> MFA_EXEMPT_PATHS = Set.of(
        "/admin/mfa", "/admin/logout", "/admin/profile", "/error"
    );

    private static final Set<String> ENFORCED_ROLES = Set.of("ROLE_ADMIN", "ROLE_SUPER_ADMIN");

    private final MfaService mfaService;
    private final boolean enforced;

    public MfaEnforcementInterceptor(MfaService mfaService, boolean enforced) {
        this.mfaService = mfaService;
        this.enforced = enforced;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {

        String path = request.getRequestURI();

        // MFA enforcement desactivado (blocktics.security.mfa.force-admin-mfa=false)
        if (!enforced) return true;

        // No interceptar rutas exentas ni assets
        if (isExempt(path)) return true;

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) return true;

        // Solo aplica a ADMIN / SUPER_ADMIN
        boolean isAdminRole = auth.getAuthorities().stream()
            .anyMatch(a -> ENFORCED_ROLES.contains(a.getAuthority()));
        if (!isAdminRole) return true;

        // Obtener userId del principal
        if (!(auth.getPrincipal() instanceof User user)) return true;

        // Si MFA no está habilitado → redirigir a setup
        if (!mfaService.isMfaEnabled(user.getId())) {
            response.sendRedirect(request.getContextPath() + "/admin/mfa?required=true");
            return false;
        }

        return true;
    }

    private boolean isExempt(String path) {
        if (path.startsWith("/css/") || path.startsWith("/js/") || path.startsWith("/images/")) return true;
        return MFA_EXEMPT_PATHS.stream().anyMatch(path::startsWith);
    }
}
