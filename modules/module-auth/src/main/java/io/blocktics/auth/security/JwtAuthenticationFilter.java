package io.blocktics.auth.security;

import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.service.JwtService;
import io.blocktics.auth.service.UserAccessLoader;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/** Carga el principal validado del JWT para que el tenant provenga de la identidad. */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final UserAccessLoader userAccessLoader;

    public JwtAuthenticationFilter(JwtService jwtService, UserRepository userRepository,
                                   UserAccessLoader userAccessLoader) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
        this.userAccessLoader = userAccessLoader;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")
                && SecurityContextHolder.getContext().getAuthentication() == null) {
            String token = header.substring(7).trim();
            try {
                if (jwtService.isTokenValid(token)) {
                    UUID userId = UUID.fromString(jwtService.extractSubject(token));
                    UUID tokenInstanceId = UUID.fromString(jwtService.extractInstanceId(token));
                    userRepository.findByIdAndInstanceId(userId, tokenInstanceId)
                        .filter(user -> user.getStatus() == User.UserStatus.ACTIVE)
                        .filter(user -> user.getInstance() != null && user.getInstance().getId().equals(tokenInstanceId))
                        .filter(user -> jwtService.matchesCredential(token, user))
                        .map(userAccessLoader::load)
                        .ifPresent(user -> {
                            var authentication = new UsernamePasswordAuthenticationToken(
                                user, null, user.getAuthorities());
                            authentication.setDetails(new WebAuthenticationDetailsSource()
                                .buildDetails(request));
                            SecurityContextHolder.getContext().setAuthentication(authentication);
                        });
                }
            } catch (RuntimeException ignored) {
                SecurityContextHolder.clearContext();
            }
        }
        filterChain.doFilter(request, response);
    }
}
