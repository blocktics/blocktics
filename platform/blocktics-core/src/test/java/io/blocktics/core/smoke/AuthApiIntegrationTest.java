package io.blocktics.core.smoke;

import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.MfaSecretRepository;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.repository.UserSessionRepository;
import io.blocktics.auth.service.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** Sesiones y MFA por la API con tokens reales (RULE-SESSION-004, RULE-AUTH-004b). */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
    "jwt.allow-ephemeral-key=true",
    "jwt.active-kid=auth-api-key-01",
    "blocktics.boot.async-post-boot=false",
    "blocktics.marketplace.enabled=false",
    "blocktics.media.storage=disk",
    "mfa.enabled=true"
})
@AutoConfigureMockMvc
class AuthApiIntegrationTest {

    private static final String API = "/api/v1/auth";
    private static final String PASSWORD = "Sesiones-Prueba#26";

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:8-alpine"))
        .withExposedPorts(6379);

    @DynamicPropertySource
    static void containerProperties(DynamicPropertyRegistry registry) throws Exception {
        POSTGRES.start();
        REDIS.start();
        String plugins = Files.createTempDirectory("bt-authapi-plugins").toString();
        String media = Files.createTempDirectory("bt-authapi-media").toString();
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("blocktics.plugins.dir", () -> plugins);
        registry.add("blocktics.media.dir", () -> media);
    }

    @Autowired MockMvc mockMvc;
    @Autowired UserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired MfaSecretRepository mfaSecretRepository;
    @Autowired UserSessionRepository sessionRepository;
    @Autowired JwtService jwtService;
    @Autowired ObjectMapper objectMapper;
    @Autowired StringRedisTemplate redisTemplate;

    @BeforeEach
    void clean() {
        mfaSecretRepository.deleteAll();
        sessionRepository.deleteAll();
        redisTemplate.getRequiredConnectionFactory().getConnection().serverCommands().flushAll();
    }

    @Test
    void closingOneSessionStopsItsTokensAndOnlyThose() throws Exception {
        activate("editor");
        activate("viewer");
        JsonNode phone = login("editor");
        JsonNode laptop = login("editor");
        JsonNode stranger = login("viewer");

        JsonNode sessions = json(call(HttpMethod.GET, "/sessions", access(phone), null));
        assertThat(sessions.size()).isEqualTo(2);
        String oneSession = sessions.get(0).get("sessionId").asString();   // una de las dos, sin orden fijo

        assertThat(call(HttpMethod.DELETE, "/sessions/" + oneSession, access(stranger), null).getStatus())
            .as("sesión de otra cuenta").isEqualTo(400);
        assertThat(status(access(phone))).isEqualTo(200);
        assertThat(status(access(laptop))).isEqualTo(200);

        assertThat(call(HttpMethod.DELETE, "/sessions/" + oneSession, access(laptop), null).getStatus()).isEqualTo(200);
        boolean phoneClosed = status(access(phone)) != 200;
        assertThat(status(access(laptop)) != 200).as("solo se cierra una").isNotEqualTo(phoneClosed);
        assertThat(refresh(phoneClosed ? phone : laptop).getStatus()).as("su renovación tampoco sirve").isEqualTo(400);
        assertThat(refresh(phoneClosed ? laptop : phone).getStatus()).isEqualTo(200);
        assertThat(status(access(stranger))).isEqualTo(200);
    }

    @Test
    void closingEverySessionAndLogoutAlsoStopRenewedTokens() throws Exception {
        activate("editor");
        JsonNode first = login("editor");
        JsonNode renewed = json(refresh(first));
        JsonNode other = login("editor");

        assertThat(call(HttpMethod.POST, "/logout", access(renewed), null).getStatus()).isEqualTo(200);
        assertThat(status(access(first))).as("misma entrada").isNotEqualTo(200);
        assertThat(refresh(renewed).getStatus()).isEqualTo(400);
        assertThat(status(access(other))).isEqualTo(200);

        assertThat(call(HttpMethod.DELETE, "/sessions", access(other), null).getStatus()).isEqualTo(200);
        assertThat(status(access(other))).isNotEqualTo(200);
        assertThat(refresh(other).getStatus()).isEqualTo(400);
        Thread.sleep(1100);   // la marca tiene precisión de un segundo
        assertThat(status(access(login("editor")))).as("puede volver a entrar").isEqualTo(200);
    }

    @Test
    void mfaCannotBeWeakenedWithTheTokenAlone() throws Exception {
        User editor = activate("editor");
        String token = access(login("editor"));
        JsonNode setup = json(call(HttpMethod.POST, "/mfa/setup", token, null));
        String backupCode = setup.get("backupCodes").get(0).asString();
        String secondCode = setup.get("backupCodes").get(1).asString();
        assertThat(call(HttpMethod.POST, "/mfa/verify", token, Map.of("verificationCode", "000000")).getStatus()).isEqualTo(400);
        var secret = mfaSecretRepository.findByUserId(editor.getId()).orElseThrow();
        secret.enable();
        mfaSecretRepository.save(secret);
        assertThat(json(call(HttpMethod.GET, "/mfa/status", token, null)).get("enabled").asBoolean()).isTrue();
        assertThat(json(call(HttpMethod.GET, "/mfa/requirement", token, null)).get("required").asBoolean()).isTrue();

        assertThat(call(HttpMethod.POST, "/mfa/backup-codes", token, null).getStatus()).isEqualTo(400);
        assertThat(call(HttpMethod.DELETE, "/mfa", token, null).getStatus()).isEqualTo(400);
        assertThat(call(HttpMethod.DELETE, "/mfa", token, Map.of("mfaCode", "malo")).getStatus()).isEqualTo(400);
        assertThat(mfaSecretRepository.isMfaEnabled(editor.getId())).isTrue();

        JsonNode codes = json(call(HttpMethod.POST, "/mfa/backup-codes", token, Map.of("mfaCode", backupCode))).get("backupCodes");
        assertThat(codes.size()).isPositive();
        assertThat(call(HttpMethod.DELETE, "/mfa", token, Map.of("mfaCode", secondCode)).getStatus())
            .as("los códigos anteriores ya no valen").isEqualTo(400);
        assertThat(call(HttpMethod.DELETE, "/mfa", token, Map.of("mfaCode", codes.get(0).asString())).getStatus()).isEqualTo(200);
        assertThat(mfaSecretRepository.isMfaEnabled(editor.getId())).isFalse();
    }

    @Test
    void remainingEndpointsAnswer() throws Exception {
        String admin = jwtService.generateAccessToken(activate("admin"));
        assertThat(call(HttpMethod.GET, "/security/stats", admin, null).getStatus()).isEqualTo(200);
        assertThat(call(HttpMethod.GET, "/rate-limit", admin, null).getStatus()).isEqualTo(200);
        assertThat(json(call(HttpMethod.GET, "/health", admin, null)).get("status").asString()).isEqualTo("OK");
        assertThat(call(HttpMethod.GET, "/sessions", null, null).getStatus()).isIn(401, 403);
    }

    private User activate(String username) {
        User user = userRepository.findByUsername(username).orElseThrow();
        user.setPasswordHash(passwordEncoder.encode(PASSWORD));
        user.setStatus(User.UserStatus.ACTIVE);
        return userRepository.save(user);
    }

    private JsonNode login(String username) throws Exception {
        MockHttpServletResponse response = call(HttpMethod.POST, "/login", null, Map.of("username", username, "password", PASSWORD));
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        return json(response);
    }

    private MockHttpServletResponse refresh(JsonNode tokens) throws Exception {
        return call(HttpMethod.POST, "/refresh", null, Map.of("refreshToken", tokens.get("refreshToken").asString()));
    }

    private int status(String token) throws Exception {
        return call(HttpMethod.GET, "/mfa/status", token, null).getStatus();
    }

    private static String access(JsonNode tokens) {
        return tokens.get("accessToken").asString();
    }

    private JsonNode json(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        return objectMapper.readTree(response.getContentAsString());
    }

    private MockHttpServletResponse call(HttpMethod method, String path, String token, Object body) throws Exception {
        var call = request(method, API + path);
        if (token != null) call.header("Authorization", "Bearer " + token);
        if (body != null) call.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
        return mockMvc.perform(call).andReturn().getResponse();
    }
}
