package io.blocktics.auth.security;

import org.springframework.security.core.GrantedAuthority;

import java.util.Collection;
import java.util.Set;

/**
 * Quién entra al panel {@code /admin} (ADR-0057 §7).
 *
 * <ul>
 *   <li>Los roles de equipo de BlockTics ({@link #STAFF_ROLES}), como hasta ahora.</li>
 *   <li>Quien tiene algún permiso en un rol global (una autoridad {@code módulo:recurso[:acción]}). Cada
 *       pantalla verifica después su propio permiso.</li>
 * </ul>
 *
 * <p>Quien solo tiene roles de sitio no entra: el negocio trabaja en las páginas privadas de su sitio.</p>
 */
public final class PanelAccess {

    private PanelAccess() {}

    public static final Set<String> STAFF_ROLES =
        Set.of("ROLE_SUPER_ADMIN", "ROLE_ADMIN", "ROLE_EDITOR", "ROLE_VIEWER");

    public static boolean canEnter(Collection<? extends GrantedAuthority> authorities) {
        if (authorities == null) return false;
        for (GrantedAuthority a : authorities) {
            String name = a.getAuthority();
            if (name == null) continue;
            if (STAFF_ROLES.contains(name)) return true;
            if (isPermission(name)) return true;
        }
        return false;
    }

    /** Autoridad de permiso (no rol ni marca de instancia). */
    static boolean isPermission(String authority) {
        return authority.indexOf(':') > 0 && !authority.startsWith("ROLE_") && !authority.startsWith("INSTANCE_")
            && !authority.startsWith("SCOPE_") && !authority.startsWith("FACTOR_");
    }
}
