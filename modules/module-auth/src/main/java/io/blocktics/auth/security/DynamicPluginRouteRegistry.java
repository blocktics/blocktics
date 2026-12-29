package io.blocktics.auth.security;

import io.blocktics.platform.security.DynamicRouteRegistry;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

/**
 * Registro dinámico fail-closed de rutas públicas expuestas por módulos cargados en caliente (ADR-0061).
 *
 * <ul>
 *   <li>Solo permite rutas explícitamente registradas por un módulo activo y para verbos HTTP permitidos.</li>
 *   <li>Bloquea prefijos reservados del núcleo ({@code /admin}, {@code /api/v1/auth}, {@code /actuator}, etc.)
 *       y comodines globales ({@code /**}) para evitar secuestro de rutas.</li>
 *   <li>Al descargar un módulo ({@link #unregisterByOwner(String)}), sus rutas se revocan de inmediato.</li>
 * </ul>
 */
@Component
public class DynamicPluginRouteRegistry implements DynamicRouteRegistry {

    private static final Logger log = LoggerFactory.getLogger(DynamicPluginRouteRegistry.class);

    private static final Set<String> ALLOWED_METHODS = Set.of(
        "GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS"
    );

    private static final List<String> RESERVED_PREFIXES = List.of(
        "/admin", "/api/v1/auth", "/api/v1/system", "/actuator", "/login", "/setup", "/.well-known"
    );

    private final PathPatternParser parser = new PathPatternParser();
    private final Map<String, CopyOnWriteArrayList<RegisteredRoute>> routesByOwner = new ConcurrentHashMap<>();

    @Override
    public void registerPublicRoute(String ownerId, String pathPattern, Set<String> httpMethods) {
        if (ownerId == null || ownerId.isBlank()) {
            throw new IllegalArgumentException("ownerId es obligatorio para registrar una ruta dinámica");
        }
        String normalizedPath = normalizeAndValidatePath(pathPattern);
        Set<String> normalizedMethods = normalizeAndValidateMethods(httpMethods);

        PathPattern parsed = parser.parse(normalizedPath);
        RegisteredRoute route = new RegisteredRoute(normalizedPath, parsed, normalizedMethods);

        routesByOwner.computeIfAbsent(ownerId.trim(), k -> new CopyOnWriteArrayList<>()).add(route);
        log.info("Ruta pública dinámica registrada: owner='{}', pattern='{}', methods={}",
            ownerId, normalizedPath, normalizedMethods);
    }

    @Override
    public void unregisterByOwner(String ownerId) {
        if (ownerId == null || ownerId.isBlank()) {
            return;
        }
        CopyOnWriteArrayList<RegisteredRoute> removed = routesByOwner.remove(ownerId.trim());
        if (removed != null && !removed.isEmpty()) {
            log.info("Revocadas {} rutas públicas dinámicas del módulo '{}'", removed.size(), ownerId);
        }
    }

    /**
     * Evalúa si la petición HTTP coincide con alguna ruta pública actualmente registrada por un plugin activo.
     */
    public boolean matches(HttpServletRequest request) {
        if (request == null || routesByOwner.isEmpty()) {
            return false;
        }
        String method = request.getMethod();
        if (method == null) {
            return false;
        }
        String upperMethod = method.toUpperCase(Locale.ROOT);
        String requestPath = extractPath(request);
        if (requestPath == null || requestPath.isBlank()) {
            return false;
        }
        PathContainer container = PathContainer.parsePath(requestPath);

        for (CopyOnWriteArrayList<RegisteredRoute> routes : routesByOwner.values()) {
            for (RegisteredRoute route : routes) {
                if (route.methods().contains(upperMethod) && route.pattern().matches(container)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Retorna una copia inmutable de los patrones registrados para un propietario (útil para auditoría/tests).
     */
    public List<String> getRegisteredPatterns(String ownerId) {
        CopyOnWriteArrayList<RegisteredRoute> routes = routesByOwner.get(ownerId);
        if (routes == null) {
            return List.of();
        }
        return routes.stream().map(RegisteredRoute::rawPattern).toList();
    }

    private String normalizeAndValidatePath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            throw new IllegalArgumentException("El patrón de ruta no puede estar vacío");
        }
        String path = rawPath.trim();
        if (!path.startsWith("/")) {
            throw new IllegalArgumentException("El patrón de ruta debe iniciar con '/': " + path);
        }
        if (path.contains("..") || path.contains("\\")) {
            throw new IllegalArgumentException("Patrón de ruta inválido (traversal detectado): " + path);
        }
        if (path.equals("/") || path.equals("/*") || path.equals("/**") || path.equals("/api/**")) {
            throw new IllegalArgumentException("Prohibido registrar comodines globales como ruta pública: " + path);
        }
        String lower = path.toLowerCase(Locale.ROOT);
        for (String reserved : RESERVED_PREFIXES) {
            if (lower.equals(reserved) || lower.startsWith(reserved + "/")) {
                throw new IllegalArgumentException("Prefijo reservado del núcleo no permitido en plugin: " + path);
            }
        }
        return path;
    }

    private Set<String> normalizeAndValidateMethods(Set<String> httpMethods) {
        if (httpMethods == null || httpMethods.isEmpty()) {
            throw new IllegalArgumentException("Debe especificar al menos un verbo HTTP permitido");
        }
        Set<String> normalized = httpMethods.stream()
            .filter(m -> m != null && !m.isBlank())
            .map(m -> m.trim().toUpperCase(Locale.ROOT))
            .collect(Collectors.toUnmodifiableSet());
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("Debe especificar al menos un verbo HTTP válido");
        }
        for (String m : normalized) {
            if (!ALLOWED_METHODS.contains(m)) {
                throw new IllegalArgumentException("Verbo HTTP no permitido en ruta dinámica: " + m);
            }
        }
        return normalized;
    }

    private String extractPath(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null) {
            return null;
        }
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            return uri.substring(contextPath.length());
        }
        return uri;
    }

    private record RegisteredRoute(String rawPattern, PathPattern pattern, Set<String> methods) {}
}
