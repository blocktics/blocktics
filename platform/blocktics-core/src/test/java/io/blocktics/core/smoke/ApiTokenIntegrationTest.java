package io.blocktics.core.smoke;

import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.service.JwtService;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.security.AccessService;
import io.blocktics.platform.security.ApiTokenFilters;
import io.blocktics.platform.security.ApiTokenScope;
import io.blocktics.platform.security.ApiTokenScopeContribution;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Tokens de API con la cadena de seguridad y la base reales (RULE-AUTH-010). */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
    "jwt.allow-ephemeral-key=true",
    "jwt.active-kid=api-token-key-01",
    "blocktics.boot.async-post-boot=false",
    "blocktics.marketplace.enabled=false",
    "blocktics.media.storage=disk"
})
@AutoConfigureMockMvc
class ApiTokenIntegrationTest {

    private static final String PASSWORD = "Tokens-Prueba#26";
    private static final Pattern TOKEN = Pattern.compile("btk_[A-Za-z0-9_-]{43}");

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:8-alpine"))
        .withExposedPorts(6379);

    @DynamicPropertySource
    static void containerProperties(DynamicPropertyRegistry registry) throws Exception {
        POSTGRES.start();
        REDIS.start();
        String plugins = Files.createTempDirectory("bt-apitoken-plugins").toString();
        String media = Files.createTempDirectory("bt-apitoken-media").toString();
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("blocktics.plugins.dir", () -> plugins);
        registry.add("blocktics.media.dir", () -> media);
    }

    /** Un módulo que acepta tokens en una de sus rutas. */
    @TestConfiguration
    static class ExportModule {
        @Bean
        ApiTokenScopeContribution exportScopes() {
            return () -> List.of(new ApiTokenScope("prueba:exportar", "Exportar la prueba"),
                new ApiTokenScope("prueba:otra", "Otra cosa"));
        }

        @Bean
        @Order(-1)
        SecurityFilterChain exportChain(HttpSecurity http, ApiTokenFilters tokens) throws Exception {
            var path = PathPatternRequestMatcher.withDefaults().matcher("/api/v1/prueba/exportar");
            return http
                .securityMatcher(request -> ApiTokenFilters.carriesToken(request) && path.matches(request))
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(tokens.requiring("prueba:exportar"), AuthorizationFilter.class)
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                .build();
        }

        @Bean
        ExportController exportController(PlatformAPI platform, AccessService access) {
            return new ExportController(platform, access);
        }
    }

    @RestController
    static class ExportController {
        private final PlatformAPI platform;
        private final AccessService access;

        ExportController(PlatformAPI platform, AccessService access) {
            this.platform = platform;
            this.access = access;
        }

        @GetMapping({"/api/v1/prueba/exportar", "/api/v1/prueba/privado"})
        String export() {
            return platform.currentUser().username() + " admin=" + access.can("user:update");
        }
    }

    @Autowired MockMvc mockMvc;
    @Autowired UserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JwtService jwtService;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired StringRedisTemplate redis;

    private User admin;
    private MockHttpSession session;

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM personal_api_tokens");
        redis.delete(redis.keys("ratelimit:*"));
        admin = userRepository.findByUsername("admin").orElseThrow();
        admin.setPasswordHash(passwordEncoder.encode(PASSWORD));
        admin.setStatus(User.UserStatus.ACTIVE);
        admin = userRepository.save(admin);
        session = null;
    }

    @Test
    void profileCreatesAndRevokesATokenThatOnlyOpensItsRoute() throws Exception {
        assertThat(panel(get("/admin/profile/tokens")).getContentAsString()).contains("Exportar la prueba", "Todavía no tienes ninguno");
        String wrong = create("incorrecta", "prueba:exportar").getContentAsString();
        assertThat(wrong).contains("La contraseña no es correcta").doesNotContain("Cópialo ahora");

        String html = create(PASSWORD, "prueba:exportar").getContentAsString();
        String token = tokenIn(html);
        assertThat(panel(get("/admin/profile/tokens")).getContentAsString())
            .as("no se vuelve a mostrar").contains("Mi app", "vence el", "sin usar").doesNotContain(token);

        MockHttpServletResponse ok = call("/api/v1/prueba/exportar", token);
        assertThat(ok.getStatus()).isEqualTo(200);
        assertThat(ok.getContentAsString()).as("sin los permisos del administrador").isEqualTo("admin admin=false");
        assertThat(ok.getCookie("JSESSIONID")).isNull();
        assertThat(call("/api/v1/prueba/exportar", token).getStatus()).as("segundo uso").isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT last_used_at IS NOT NULL FROM personal_api_tokens", Boolean.class)).isTrue();

        assertThat(call("/api/v1/prueba/privado", token).getStatus()).as("otra ruta").isIn(401, 403);
        assertThat(call("/api/v1/auth/tokens", token).getStatus()).as("no crea ni lista tokens").isIn(401, 403);
        assertThat(call("/admin/profile", token).getStatus()).as("no entra al panel").isNotEqualTo(200);

        String id = jdbc.queryForObject("SELECT id::text FROM personal_api_tokens", String.class);
        assertThat(panel(post("/admin/profile/tokens/" + id + "/revoke")).getContentAsString()).contains("Todavía no tienes ninguno");
        assertThat(call("/api/v1/prueba/exportar", token).getStatus()).as("revocado").isEqualTo(401);
    }

    @Test
    void rejectsWrongScopeExpiredTokensAndInactiveOwners() throws Exception {
        assertThat(call("/api/v1/prueba/exportar", tokenIn(create(PASSWORD, "prueba:otra").getContentAsString())).getStatus())
            .isEqualTo(403);
        assertThat(call("/api/v1/prueba/exportar", "btk_inventado").getStatus()).isEqualTo(401);

        String token = tokenIn(create(PASSWORD, "prueba:exportar").getContentAsString());
        jdbc.update("UPDATE users SET status = 'INACTIVE' WHERE id = ?", admin.getId());
        assertThat(call("/api/v1/prueba/exportar", token).getStatus()).as("dueño inactivo").isEqualTo(401);
        jdbc.update("UPDATE users SET status = 'ACTIVE' WHERE id = ?", admin.getId());
        assertThat(call("/api/v1/prueba/exportar", token).getStatus()).isEqualTo(200);
        jdbc.update("UPDATE personal_api_tokens SET expires_at = now() - interval '1 minute'");
        assertThat(call("/api/v1/prueba/exportar", token).getStatus()).as("vencido").isEqualTo(401);
    }

    @Test
    void apiAlsoAsksForThePassword() throws Exception {
        assertThat(createByApi(null).getStatus()).isEqualTo(400);
        MockHttpServletResponse created = createByApi(PASSWORD);
        assertThat(created.getStatus()).isEqualTo(200);
        assertThat(call("/api/v1/prueba/exportar", tokenIn(created.getContentAsString())).getStatus()).isEqualTo(200);
    }

    private MockHttpServletResponse create(String password, String scope) throws Exception {
        return panel(post("/admin/profile/tokens").param("name", "Mi app").param("scopes", scope)
            .param("days", "30").param("password", password));
    }

    private MockHttpServletResponse createByApi(String password) throws Exception {
        var body = new java.util.HashMap<String, Object>(Map.of("name", "Por API", "scopes", List.of("prueba:exportar")));
        if (password != null) body.put("password", password);
        return mockMvc.perform(post("/api/v1/auth/tokens").contentType(MediaType.APPLICATION_JSON)
            .header("Authorization", "Bearer " + jwtService.generateAccessToken(admin))
            .content(json.writeValueAsString(body))).andReturn().getResponse();
    }

    private MockHttpServletResponse panel(MockHttpServletRequestBuilder request) throws Exception {
        MockHttpServletResponse response = mockMvc.perform(request.session(session()).with(csrf()))
            .andReturn().getResponse();
        assertThat(response.getStatus()).as(response.getRedirectedUrl()).isEqualTo(200);
        return response;
    }

    private MockHttpSession session() throws Exception {
        if (session == null) {
            session = new MockHttpSession();
            mockMvc.perform(post("/login").session(session).with(csrf()).param("username", "admin").param("password", PASSWORD));
        }
        return session;
    }

    private MockHttpServletResponse call(String path, String token) throws Exception {
        return mockMvc.perform(get(path).header("Authorization", "Bearer " + token)).andReturn().getResponse();
    }

    private static String tokenIn(String text) {
        Matcher matcher = TOKEN.matcher(text);
        assertThat(matcher.find()).as(text).isTrue();
        return matcher.group();
    }
}
