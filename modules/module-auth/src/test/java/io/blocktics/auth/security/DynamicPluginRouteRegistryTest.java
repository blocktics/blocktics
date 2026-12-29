package io.blocktics.auth.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class DynamicPluginRouteRegistryTest {

    private DynamicPluginRouteRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new DynamicPluginRouteRegistry();
    }

    @Test
    void matchesRegisteredPublicRouteAndRevokesOnUnregister() {
        registry.registerPublicRoute("ciudad-rest", "/api/v1/ciudad/public/**", Set.of("GET", "POST"));

        MockHttpServletRequest getReq = new MockHttpServletRequest("GET", "/api/v1/ciudad/public/places");
        MockHttpServletRequest postReq = new MockHttpServletRequest("POST", "/api/v1/ciudad/public/reports");
        MockHttpServletRequest deleteReq = new MockHttpServletRequest("DELETE", "/api/v1/ciudad/public/places/1");
        MockHttpServletRequest adminReq = new MockHttpServletRequest("GET", "/api/v1/ciudad/admin/places");

        assertTrue(registry.matches(getReq));
        assertTrue(registry.matches(postReq));
        assertFalse(registry.matches(deleteReq), "Verbo no registrado debe ser denegado (fail-closed)");
        assertFalse(registry.matches(adminReq), "Ruta no registrada debe ser denegada (fail-closed)");

        registry.unregisterByOwner("ciudad-rest");
        assertFalse(registry.matches(getReq), "Al descargar el módulo la ruta debe revocarse al instante");
    }

    @Test
    void blocksReservedCorePrefixesAndGlobalWildcards() {
        assertThrows(IllegalArgumentException.class,
            () -> registry.registerPublicRoute("evil", "/admin/**", Set.of("GET")));
        assertThrows(IllegalArgumentException.class,
            () -> registry.registerPublicRoute("evil", "/api/v1/auth/login", Set.of("POST")));
        assertThrows(IllegalArgumentException.class,
            () -> registry.registerPublicRoute("evil", "/actuator/env", Set.of("GET")));
        assertThrows(IllegalArgumentException.class,
            () -> registry.registerPublicRoute("evil", "/**", Set.of("GET")));
        assertThrows(IllegalArgumentException.class,
            () -> registry.registerPublicRoute("evil", "/api/**", Set.of("GET")));
        assertThrows(IllegalArgumentException.class,
            () -> registry.registerPublicRoute("evil", "/api/v1/ciudad/../auth/login", Set.of("GET")));
    }
}
