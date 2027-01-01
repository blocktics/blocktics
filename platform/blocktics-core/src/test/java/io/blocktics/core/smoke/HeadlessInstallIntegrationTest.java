package io.blocktics.core.smoke;

import io.blocktics.auth.domain.MfaSecret;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.MfaSecretRepository;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.service.MfaService;
import io.blocktics.auth.web.LoginStage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Instalación nueva desde archivos sobre una base recién migrada: deja un SUPER_ADMIN que puede entrar (RULE-SETUP-002). */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
    "jwt.allow-ephemeral-key=true",
    "jwt.active-kid=headless-key-01",
    "blocktics.boot.async-post-boot=false",
    "blocktics.marketplace.enabled=false",
    "blocktics.media.storage=disk",
    "blocktics.initializer.headless=true",
    "blocktics.initializer.site-name=Panaderia Ana",
    "blocktics.initializer.admin-username=admin",
    "blocktics.initializer.admin-email=admin@prueba.example.com",
    "blocktics.initializer.admin-password=" + HeadlessInstallIntegrationTest.PASSWORD
})
@AutoConfigureMockMvc
class HeadlessInstallIntegrationTest {

    static final String PASSWORD = "Headless-Install#26-Bt";

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:8-alpine"))
        .withExposedPorts(6379);

    @DynamicPropertySource
    static void containerProperties(DynamicPropertyRegistry registry) {
        POSTGRES.start();
        REDIS.start();
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("blocktics.plugins.dir", () -> tempDir("bt-headless-plugins"));
        registry.add("blocktics.media.dir", () -> tempDir("bt-headless-media"));
    }

    @Autowired MockMvc mockMvc;
    @Autowired UserRepository userRepository;
    @Autowired MfaService mfaService;
    @Autowired MfaSecretRepository mfaSecretRepository;
    @Autowired JdbcTemplate jdbcTemplate;

    @Test
    void configuredAccountCanAdministerThePlatform() throws Exception {
        assertThat(userRepository.findActiveByRoleNames(List.of("SUPER_ADMIN")))
            .extracting(User::getUsername).containsExactly("admin");
        assertThat(userRepository.findAll()).filteredOn(user -> user.getStatus() == User.UserStatus.ACTIVE)
            .extracting(User::getUsername).containsExactly("admin");

        MockHttpSession session = (MockHttpSession) mockMvc.perform(post("/login").with(csrf())
            .param("username", "admin").param("password", PASSWORD)).andReturn().getRequest().getSession(false);
        assertThat(session).isNotNull();
        assertThat(mockMvc.perform(get("/admin/monitoring").session(session)).andReturn().getResponse().getRedirectedUrl())
            .as("fuera de desarrollo, primero configura MFA").isEqualTo("/admin/mfa?required=true");
        assertThat(mockMvc.perform(get("/admin/mfa").session(session)).andReturn().getResponse().getStatus()).isEqualTo(200);

        assertThat(mockMvc.perform(post("/admin/mfa/setup").with(csrf()).session(session)).andReturn().getResponse().getContentAsString())
            .as("la pantalla muestra cómo se verá la cuenta").contains("BlockTics - Panaderia Ana", "admin@prueba.example.com");
        assertThat(userRepository.findAll()).filteredOn(user -> !"admin".equals(user.getUsername()))
            .extracting(User::getEmail).isNotEmpty().allMatch(email -> email.endsWith("@blocktics.org"));

        MfaSecret secret = mfaSecretRepository.findByUserId(setUpMfa()).orElseThrow();
        secret.enable();
        mfaSecretRepository.save(secret);
        assertThat(mockMvc.perform(get("/admin/monitoring").session(session)).andReturn().getResponse().getStatus())
            .as("pantalla solo para SUPER_ADMIN").isEqualTo(200);
    }

    /** RULE-AUTH-011 */
    @Test
    void loginShowsTheSiteAndKeepsTheBlockTicsCredit() throws Exception {
        jdbcTemplate.update("""
            INSERT INTO sites (instance_id, organization_id, name, code, domain, config)
            SELECT instance_id, id, 'Panadería Ana', 'panaderia', 'panaderia.test', '{"theme": {"logoUrl": "/cms/panaderia/logo.svg"}}'::jsonb
            FROM organizations LIMIT 1""");
        String login = mockMvc.perform(get("/login").with(onSite())).andReturn().getResponse().getContentAsString();
        assertThat(login).contains("Iniciar sesión — Panadería Ana", "/cms/panaderia/logo.svg", "Volver al sitio", "Desarrollado sobre", "https://www.blocktics.org")
            .doesNotContain("blocktics-logo.svg");

        MockHttpSession pending = new MockHttpSession();
        new LoginStage(UUID.randomUUID(), true, false).saveIn(pending);
        assertThat(mockMvc.perform(get("/login/mfa").with(onSite()).session(pending)).andReturn().getResponse().getContentAsString())
            .contains("Introduce tu código", "Volver al sitio").doesNotContain("blocktics-logo.svg");
    }

    private static RequestPostProcessor onSite() {
        return request -> {
            request.setServerName("panaderia.test");
            return request;
        };
    }

    private UUID setUpMfa() {
        User admin = userRepository.findByUsername("admin").orElseThrow();
        MfaService.MfaSetupResponse setup = mfaService.setupMfa(admin.getId(), admin.getUsername());
        assertThat(setup.account()).isEqualTo("admin@prueba.example.com");
        assertThat(setup.issuer()).as("nombre del proyecto, no el sembrado").isEqualTo("BlockTics - Panaderia Ana");
        return admin.getId();
    }

    private static String tempDir(String prefix) {
        try {
            return Files.createTempDirectory(prefix).toAbsolutePath().toString();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
