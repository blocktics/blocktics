package io.blocktics.auth.config;

import io.blocktics.auth.passkey.PasskeyLoginConfigurer;
import org.springframework.security.config.Customizer;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.security.AccessRefreshFilter;
import io.blocktics.auth.security.DynamicPluginRouteRegistry;
import io.blocktics.auth.security.JwtAuthenticationFilter;
import io.blocktics.auth.service.AccessVersion;
import io.blocktics.auth.service.UserAccessLoader;
import io.blocktics.auth.web.AdminFormLoginHandler;
import io.blocktics.auth.web.ExpiredSessionStrategy;
import io.blocktics.auth.web.MfaLoginFilter;
import io.blocktics.auth.web.PasswordChangeFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.session.HttpSessionEventPublisher;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    /**
     * CSP del panel y del sitio público. Las vistas actuales usan scripts inline, Tailwind CDN (JIT)
     * y Alpine.js, por lo que script-src todavía requiere 'unsafe-inline' y 'unsafe-eval'.
     * La defensa principal contra XSS es el saneamiento del HTML del CMS; esta política limita
     * orígenes externos, plugins, base-uri, framing y destinos de formularios.
     * Hosts adicionales para Client Extensions remotas: blocktics.security.csp.extra-script-src.
     */
    private static final String CSP_TEMPLATE =
        "default-src 'self'; " +
        "script-src 'self' 'unsafe-inline' 'unsafe-eval' https://cdn.tailwindcss.com https://cdn.jsdelivr.net https://unpkg.com%s; " +
        "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com https://cdn.jsdelivr.net https://unpkg.com; " +
        "font-src 'self' data: https://fonts.gstatic.com https://cdn.jsdelivr.net; " +
        "img-src 'self' data: blob: https:; " +
        "media-src 'self' https:; " +
        "connect-src 'self'; " +
        "frame-src 'self' https://www.youtube-nocookie.com https://www.youtube.com https://player.vimeo.com; " +
        "object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'self'";

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final AdminFormLoginHandler adminFormLoginHandler;
    private final String contentSecurityPolicy;
    private final String sessionCookieName;
    private final List<String> corsAllowedOrigins;

    public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter,
                          AdminFormLoginHandler adminFormLoginHandler,
                          @Value("${blocktics.security.csp.extra-script-src:}") String extraScriptSrc,
                          @Value("${server.servlet.session.cookie.name:JSESSIONID}") String sessionCookieName,
                          @Value("${blocktics.security.cors.allowed-origins:}") List<String> corsAllowedOrigins) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
        this.adminFormLoginHandler = adminFormLoginHandler;
        String extra = extraScriptSrc == null || extraScriptSrc.isBlank()
            ? "" : " " + extraScriptSrc.trim().replaceAll("[;\\r\\n]", "");
        this.contentSecurityPolicy = String.format(CSP_TEMPLATE, extra);
        this.sessionCookieName = sessionCookieName == null || sessionCookieName.isBlank()
            ? "JSESSIONID" : sessionCookieName.trim();
        this.corsAllowedOrigins = corsAllowedOrigins;
    }

    // Order(0): rutas públicas registradas dinámicamente por plugins hot-deploy (ADR-0061, fail-closed)
    @Bean
    @Order(0)
    public SecurityFilterChain dynamicPluginPublicSecurityFilterChain(
            HttpSecurity http,
            DynamicPluginRouteRegistry dynamicRouteRegistry) throws Exception {
        http
            .securityMatcher(dynamicRouteRegistry::matches)
            .csrf(AbstractHttpConfigurer::disable)
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(dynamicRouteRegistry::matches).permitAll()
                .anyRequest().denyAll()
            );
        return http.build();
    }

    // Order(1): /api/** — STATELESS, JWT, sin sesión
    @Bean
    @Order(1)
    public SecurityFilterChain apiSecurityFilterChain(HttpSecurity http) throws Exception {
        http
            .securityMatcher("/api/**")
            .csrf(AbstractHttpConfigurer::disable)
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(
                    "/api/v1/auth/login",
                    "/api/v1/auth/refresh",
                    "/api/v1/auth/introspect",
                    "/api/v1/auth/mfa/authenticate",
                    "/api/v1/auth/health",
                    "/api/v1/system/boot-status"
                ).permitAll()
                .anyRequest().authenticated()
            );
        return http.build();
    }

    /** Páginas y archivos que ve cualquier visitante sin iniciar sesión. */
    private static final String[] PUBLIC_PAGES = {
        "/",
        "/css/**", "/js/**", "/images/**",
        "/cms/**", "/extensions/**",
        "/favicon.ico", "/robots.txt", "/sitemap.xml",
        "/public", "/public/**",
        "/p", "/p/**",
        "/w", "/w/**"
    };

    private static RequestMatcher anyOf(String... patterns) {
        return new OrRequestMatcher(java.util.Arrays.stream(patterns)
            .<RequestMatcher>map(PathPatternRequestMatcher.withDefaults()::matcher)
            .toList());
    }

    // Order(2): admin panel Thymeleaf — sesión, form login, CSRF activo
    @Bean
    @Order(2)
    public SecurityFilterChain adminSecurityFilterChain(HttpSecurity http,
                                                        UserRepository userRepository,
                                                        UserAccessLoader userAccessLoader,
                                                        AccessVersion accessVersion,
                                                        PasskeyLoginConfigurer.Dependencies passkeys,
                                                        @Value("${security.session.max-concurrent:3}") int maxConcurrentSessions) throws Exception {
        http
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(
                    "/login", "/login/**",
                    "/setup", "/setup/**",
                    "/.well-known/jwks.json",
                    "/actuator/health",
                    "/actuator/health/**",
                    "/error"
                ).permitAll()
                .requestMatchers(PUBLIC_PAGES).permitAll()
                // ADR-0057 §7: roles de equipo o algún permiso en un rol global; cada pantalla mira el suyo.
                .requestMatchers("/admin/**").access((authentication, context) ->
                    new org.springframework.security.authorization.AuthorizationDecision(
                        authentication.get() != null && authentication.get().isAuthenticated()
                            && io.blocktics.auth.security.PanelAccess.canEnter(authentication.get().getAuthorities())))
                .anyRequest().authenticated()
            )
            .formLogin(form -> form
                .loginPage("/login")
                .successHandler(adminFormLoginHandler)   // RULE-AUTH-002/003
                .failureHandler(adminFormLoginHandler)
                .permitAll()
            )
            .with(new PasskeyLoginConfigurer(passkeys), Customizer.withDefaults())   // ADR-0062
            .addFilterBefore(new MfaLoginFilter(), AuthorizationFilter.class)
            .addFilterBefore(new PasswordChangeFilter(), AuthorizationFilter.class)
            // ADR-0057: recalcula los permisos de la sesión si cambiaron roles o asignaciones
            .addFilterBefore(new AccessRefreshFilter(userRepository, userAccessLoader, accessVersion),
                AuthorizationFilter.class)
            .headers(headers -> headers
                .contentSecurityPolicy(csp -> csp.policyDirectives(contentSecurityPolicy))
                .frameOptions(frame -> frame.sameOrigin())
                .referrerPolicy(ref -> ref.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
            )
            .logout(logout -> logout
                .logoutRequestMatcher(PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/admin/logout"))
                .logoutSuccessUrl("/login?logout")
                .invalidateHttpSession(true)
                .deleteCookies(sessionCookieName)
                .permitAll()
            )
            // RULE-SESSION-001: al superar el máximo se expira la sesión más vieja. Sin expiredUrl, Spring Security
            // responde a la sesión expirada con un 200 y un texto plano; se lleva al login con un aviso, salvo en
            // las páginas públicas, que se muestran como a cualquier visitante.
            .sessionManagement(session -> session
                .maximumSessions(maxConcurrentSessions)
                .expiredSessionStrategy(new ExpiredSessionStrategy(anyOf(PUBLIC_PAGES))));
        return http.build();
    }

    /**
     * Publica la destrucción de sesiones HTTP (logout, timeout) para que el registro de sesiones concurrentes
     * deje de contarlas. Spring Security lo exige con {@code maximumSessions}; sin él el registro solo crece.
     */
    @Bean
    public static HttpSessionEventPublisher httpSessionEventPublisher() {
        return new HttpSessionEventPublisher();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOriginPatterns(corsAllowedOrigins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }

    /** Estático: el manejador de login lo necesita antes de que exista esta configuración. */
    @Bean
    public static PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }
}
