package io.blocktics.auth.security;

import java.util.Objects;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.service.AccessVersion;
import io.blocktics.auth.service.UserAccessLoader;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;

/**
 * Recalcula los permisos de la sesión cuando cambiaron roles o asignaciones (ADR-0057 §5), sin pedir
 * que el usuario vuelva a iniciar sesión.
 *
 * <p>Compara la versión con la que se cargó el usuario de la sesión con {@link AccessVersion}. Si es
 * anterior, relee el usuario y sus permisos y guarda la autenticación nueva en la sesión. Si el usuario
 * ya no existe, no está activo o cambió su contraseña, cierra la autenticación.</p>
 *
 * <p>La versión solo cambia con lo que pasa por la aplicación en esta réplica. Por eso, además, cada sesión
 * vuelve a leer su usuario cada {@link #DEFAULT_RECHECK} como máximo: así se cierra la sesión de un usuario
 * borrado, desactivado o bloqueado por SQL, desde otra réplica o al restaurar un respaldo, y se toman los
 * roles cambiados fuera de la aplicación.</p>
 *
 * <p>No es un {@code @Component} a propósito: lo agrega {@code SecurityConfig} a la cadena del panel,
 * para que Spring Boot no lo registre además como filtro global.</p>
 */
public class AccessRefreshFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(AccessRefreshFilter.class);

    /** Cada cuánto, como máximo, una sesión vuelve a comprobar su usuario aunque la versión no haya cambiado. */
    public static final Duration DEFAULT_RECHECK = Duration.ofSeconds(60);
    /** Atributo de sesión: instante (epoch ms) de la última comprobación del usuario. */
    static final String CHECKED_AT = AccessRefreshFilter.class.getName() + ".checkedAt";

    private final UserRepository userRepository;
    private final UserAccessLoader userAccessLoader;
    private final AccessVersion accessVersion;
    private final SecurityContextRepository contextRepository;
    private final Duration recheck;
    private final Clock clock;

    public AccessRefreshFilter(UserRepository userRepository, UserAccessLoader userAccessLoader,
                               AccessVersion accessVersion) {
        this(userRepository, userAccessLoader, accessVersion, new HttpSessionSecurityContextRepository(),
            DEFAULT_RECHECK, Clock.systemUTC());
    }

    AccessRefreshFilter(UserRepository userRepository, UserAccessLoader userAccessLoader,
                        AccessVersion accessVersion, SecurityContextRepository contextRepository,
                        Duration recheck, Clock clock) {
        this.userRepository = userRepository;
        this.userAccessLoader = userAccessLoader;
        this.accessVersion = accessVersion;
        this.contextRepository = contextRepository;
        this.recheck = recheck;
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof UsernamePasswordAuthenticationToken
                && auth.getPrincipal() instanceof User sessionUser
                && (sessionUser.getAccessVersion() != accessVersion.current() || dueForCheck(request))) {
            refresh(sessionUser, auth, request, response);
        }
        filterChain.doFilter(request, response);
    }

    /**
     * ¿Toca volver a leer el usuario? Sí si pasó {@link #recheck} desde la última vez. La primera petición de
     * una sesión solo anota la hora: el usuario se acaba de cargar al iniciar sesión.
     */
    private boolean dueForCheck(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) return false;
        long now = clock.millis();
        Object last = session.getAttribute(CHECKED_AT);
        if (!(last instanceof Long at)) {
            session.setAttribute(CHECKED_AT, now);
            return false;
        }
        return now - at >= recheck.toMillis();
    }

    private void refresh(User sessionUser, Authentication previous,
                         HttpServletRequest request, HttpServletResponse response) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        User fresh = userRepository.findById(sessionUser.getId())
            .filter(u -> u.getStatus() == User.UserStatus.ACTIVE)
            // RULE-SESSION-005: la sesión se abrió con otra contraseña
            .filter(u -> Objects.equals(u.getPasswordHash(), sessionUser.getPasswordHash()))
            .map(userAccessLoader::load)
            .orElse(null);
        if (fresh != null) {
            var updated = new UsernamePasswordAuthenticationToken(fresh, null, fresh.getAuthorities());
            updated.setDetails(previous.getDetails());
            context.setAuthentication(updated);
            log.debug("Permisos de la sesión recalculados para {}", fresh.getUsername());
        } else {
            log.info("Sesión cerrada: el usuario {} ya no existe, no está activo o cambió su contraseña", sessionUser.getId());
        }
        SecurityContextHolder.setContext(context);
        // Sin sesión no se guarda nada: si se cerró mientras se consultaba, guardar crearía otra con esta cuenta
        HttpSession session = request.getSession(false);
        if (session != null) {
            contextRepository.saveContext(context, request, response);
            session.setAttribute(CHECKED_AT, clock.millis());
        }
    }
}
