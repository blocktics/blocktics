package io.blocktics.core.smoke;

import io.blocktics.auth.domain.MfaSecret;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.MfaSecretRepository;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.service.MfaService;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Una instalación nueva de punta a punta sobre una base recién migrada: asistente con código (RULE-SETUP-001), cambio
 * obligatorio de una contraseña publicada (RULE-USER-004) y login por API en dos pasos (RULE-AUTH-004).
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
    "jwt.allow-ephemeral-key=true",
    "jwt.active-kid=fresh-key-01",
    "blocktics.boot.async-post-boot=false",
    "blocktics.marketplace.enabled=false",
    "blocktics.media.storage=disk",
    "blocktics.setup.token=" + FreshInstallIntegrationTest.CODE
})
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class FreshInstallIntegrationTest {

    static final String CODE = "codigo-de-prueba-0123456789";
    private static final String PASSWORD = "Fresh-Install#26-Bt";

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
        registry.add("blocktics.plugins.dir", () -> tempDir("bt-fresh-plugins"));
        registry.add("blocktics.media.dir", () -> tempDir("bt-fresh-media"));
    }

    @Autowired MockMvc mockMvc;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired UserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired MfaService mfaService;
    @Autowired MfaSecretRepository mfaSecretRepository;
    @Autowired ObjectMapper objectMapper;

    @Test
    @Order(1)
    void wizardCreatesTheFirstAdminAndSurvivesAFailedCommit() throws Exception {
        assertThat(userRepository.findAll()).hasSize(5).allMatch(user -> user.getStatus() == User.UserStatus.INACTIVE);

        MockHttpSession session = new MockHttpSession();
        assertThat(redirect(session, "/setup/confirm")).isEqualTo("/setup");
        assertThat(mockMvc.perform(post("/setup/unlock").with(csrf()).session(session).param("code", "otro-codigo-cualquiera"))
            .andReturn().getResponse().getContentAsString()).contains("El código no es correcto");
        String planted = session.getId();
        assertThat(redirect(session, "/setup/unlock", "code", CODE)).isEqualTo("/setup");
        assertThat(session.getId()).isNotEqualTo(planted);

        assertThat(redirect(session, "/setup/step1", "siteName", "Prueba", "organizationName", "Org",
            "domain", "prueba.example.com")).isEqualTo("/setup/step2");
        assertThat(redirect(session, "/setup/step2", "adminUsername", "ana", "adminEmail", "ana@example.com",
            "adminPassword", PASSWORD, "adminPasswordConfirm", PASSWORD)).isEqualTo("/setup/step3");
        assertThat(redirect(session, "/setup/step3", "installCms", "true")).isEqualTo("/setup/confirm");

        // Un trigger diferido falla justo en el commit, después de que todo el código terminó bien
        jdbcTemplate.execute("CREATE FUNCTION fail_commit() RETURNS trigger LANGUAGE plpgsql AS "
            + "$$ BEGIN RAISE EXCEPTION 'fallo en el commit'; END $$");
        jdbcTemplate.execute("CREATE CONSTRAINT TRIGGER fail_commit AFTER INSERT ON users "
            + "DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION fail_commit()");
        assertThat(redirect(session, "/setup/confirm")).isEqualTo("/setup/confirm");
        assertThat(userRepository.findByUsername("ana")).isEmpty();
        jdbcTemplate.execute("DROP TRIGGER fail_commit ON users");

        assertThat(redirect(session, "/setup/confirm")).isEqualTo("/setup/done");
        assertThat(userRepository.findActiveByRoleNames(List.of("SUPER_ADMIN")))
            .extracting(User::getUsername).containsExactly("ana");
        assertThat(redirect(new MockHttpSession(), "/setup/unlock", "code", CODE)).isEqualTo("/admin");
        assertThat(login("ana", PASSWORD).getResponse().getRedirectedUrl()).isEqualTo("/inicio");
    }

    @Test
    @Order(2)
    void publishedPasswordOnlyAllowsChangingIt() throws Exception {
        User editor = userRepository.findByUsername("editor").orElseThrow();
        editor.setPasswordHash(passwordEncoder.encode("Editor1234!"));
        editor.setStatus(User.UserStatus.ACTIVE);
        userRepository.save(editor);

        MockHttpSession session = (MockHttpSession) login("editor", "Editor1234!").getRequest().getSession(false);
        assertThat(mockMvc.perform(get("/admin/dashboard").session(session)).andReturn().getResponse().getRedirectedUrl())
            .isEqualTo("/admin/profile");
        assertThat(mockMvc.perform(get("/admin/profile").session(session)).andReturn().getResponse().getContentAsString())
            .contains("todavía usa la contraseña inicial");

        changePassword(session, "Editor1234!", "EditorSecure2024!");
        assertThat(mockMvc.perform(get("/admin/dashboard").session(session)).andReturn().getResponse().getRedirectedUrl())
            .as("otra contraseña publicada no sirve").isEqualTo("/admin/profile");
        changePassword(session, "Editor1234!", PASSWORD);
        assertThat(mockMvc.perform(get("/admin/dashboard").session(session)).andReturn().getResponse().getStatus())
            .isEqualTo(200);
    }

    @Test
    @Order(3)
    void apiNeedsThePasswordBeforeTheMfaCode() throws Exception {
        User ana = userRepository.findByUsername("ana").orElseThrow();
        assertThat(api("login", Map.of("username", "ana", "password", PASSWORD)).path("message").asString(""))
            .as("SUPER_ADMIN sin MFA configurado").contains("configurar MFA");

        String[] backupCodes = mfaService.setupMfa(ana.getId(), "ana").backupCodes();
        MfaSecret secret = mfaSecretRepository.findByUserId(ana.getId()).orElseThrow();
        secret.enable();
        mfaSecretRepository.save(secret);

        assertThat(api("mfa/authenticate", Map.of("username", "ana", "mfaCode", backupCodes[0])).path("status").asString(""))
            .as("solo con el código MFA").isEqualTo("ERROR");

        JsonNode login = api("login", Map.of("username", "ana", "password", PASSWORD));
        assertThat(login.path("status").asString("")).isEqualTo("MFA_REQUIRED");
        assertThat(login.path("accessToken").asString("")).isEmpty();
        String challenge = login.path("mfaToken").asString("");
        JsonNode session = api("mfa/authenticate", Map.of("mfaToken", challenge, "mfaCode", backupCodes[0]));
        assertThat(session.path("status").asString("")).isEqualTo("SUCCESS");
        assertThat(api("mfa/authenticate", Map.of("mfaToken", challenge, "mfaCode", backupCodes[1])).path("status").asString(""))
            .as("el reto sirve una sola vez").isEqualTo("ERROR");

        Map<String, String> refresh = Map.of("refreshToken", session.path("refreshToken").asString(""));
        assertThat(api("refresh", refresh).path("status").asString("")).isEqualTo("SUCCESS");
        assertThat(api("refresh", refresh).path("status").asString("")).as("refresh repetido").isEqualTo("ERROR");
    }

    private JsonNode api(String path, Map<String, String> body) throws Exception {
        return objectMapper.readTree(mockMvc.perform(post("/api/v1/auth/" + path)
            .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
            .andReturn().getResponse().getContentAsString());
    }

    private MvcResult login(String username, String password) throws Exception {
        return mockMvc.perform(post("/login").with(csrf()).param("username", username).param("password", password)).andReturn();
    }

    private void changePassword(MockHttpSession session, String current, String next) throws Exception {
        redirect(session, "/admin/profile/change-password",
            "currentPassword", current, "newPassword", next, "confirmPassword", next);
    }

    private String redirect(MockHttpSession session, String path, String... params) throws Exception {
        var request = post(path).with(csrf()).session(session);
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mockMvc.perform(request).andReturn().getResponse().getRedirectedUrl();
    }

    private static String tempDir(String prefix) {
        try {
            return Files.createTempDirectory(prefix).toAbsolutePath().toString();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
