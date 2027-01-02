package io.blocktics.auth.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.cors.CorsConfiguration;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityConfigCorsTest {

    @Test
    void rejectsEveryOriginWhenNoneIsConfigured() {
        CorsConfiguration cors = corsFor(List.of());

        assertThat(cors.checkOrigin("https://portal.example.com")).isNull();
        assertThat(cors.checkOrigin("https://portal.blocktics.io")).isNull();
    }

    @Test
    void acceptsOnlyTheConfiguredOrigins() {
        CorsConfiguration cors = corsFor(List.of("https://*.example.com"));

        assertThat(cors.checkOrigin("https://portal.example.com")).isEqualTo("https://portal.example.com");
        assertThat(cors.checkOrigin("https://example.com.atacante.test")).isNull();
    }

    private static CorsConfiguration corsFor(List<String> origins) {
        SecurityConfig config = new SecurityConfig(null, null, "", "", origins);
        return config.corsConfigurationSource().getCorsConfiguration(new MockHttpServletRequest("POST", "/api/v1/auth/login"));
    }
}
