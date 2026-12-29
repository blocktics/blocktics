package io.blocktics.core.smoke;

import io.blocktics.auth.domain.MfaSecret;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.MfaSecretRepository;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.service.MfaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.nio.file.Files;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Passkeys en el panel con la cadena de seguridad real y un autenticador simulado (ADR-0062, RULE-AUTH-009). */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
    "jwt.allow-ephemeral-key=true",
    "jwt.active-kid=passkey-key-01",
    "blocktics.boot.async-post-boot=false",
    "blocktics.marketplace.enabled=false",
    "blocktics.media.storage=disk",
    "blocktics.security.passkeys.rp-id=" + PasskeyIntegrationTest.HOST
})
@AutoConfigureMockMvc
class PasskeyIntegrationTest {

    static final String HOST = "panel.example.com";
    private static final String ORIGIN = "https://" + HOST;
    private static final String PASSWORD = "Passkey-Prueba#26";

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:8-alpine"))
        .withExposedPorts(6379);

    @DynamicPropertySource
    static void containerProperties(DynamicPropertyRegistry registry) throws Exception {
        POSTGRES.start();
        REDIS.start();
        String plugins = Files.createTempDirectory("bt-passkey-plugins").toString();
        String media = Files.createTempDirectory("bt-passkey-media").toString();
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("blocktics.plugins.dir", () -> plugins);
        registry.add("blocktics.media.dir", () -> media);
    }

    private static int nextIp = 1;

    @Autowired MockMvc mockMvc;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired UserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired MfaService mfaService;
    @Autowired io.blocktics.auth.service.JwtService jwtService;
    @Autowired io.blocktics.auth.service.AuthService authService;
    @Autowired MfaSecretRepository mfaSecretRepository;
    @Autowired ObjectMapper objectMapper;
    @Autowired StringRedisTemplate redisTemplate;

    private SoftwareAuthenticator device;
    private String ip;

    @BeforeEach
    void freshDevice() throws Exception {
        device = new SoftwareAuthenticator(HOST, ORIGIN);
        ip = "10.0.0." + nextIp++;
        jdbcTemplate.update("DELETE FROM user_passkeys");
        redisTemplate.delete(redisTemplate.keys("ratelimit:*"));
    }

    @Test
    void passkeyReplacesPasswordAndCodeAndRenewsTheSession() throws Exception {
        User admin = activate("admin");
        MockHttpSession withPassword = passwordLogin("admin");
        assertThat(startRegistration(withPassword, "otra-contraseña").getStatus()).isEqualTo(400);
        register(withPassword, device);

        assertThat(page("/admin/dashboard", passkeyLogin(device)).getRedirectedUrl())
            .as("un administrador sin TOTP tiene que configurarlo").startsWith("/admin/mfa");

        mfaService.setupMfa(admin.getId(), "admin");
        MfaSecret secret = mfaSecretRepository.findByUserId(admin.getId()).orElseThrow();
        secret.enable();
        mfaSecretRepository.save(secret);

        MockHttpSession session = new MockHttpSession();
        String challenge = challenge(session);
        String planted = session.getId();
        assertThat(sendAssertion(session, device.get(challenge)).getStatus()).isEqualTo(200);
        assertThat(session.getId()).isNotEqualTo(planted);
        assertThat(page("/admin/dashboard", session).getStatus()).as("sin pedir el código").isEqualTo(200);
        assertThat(page("/admin/profile", session).getContentAsString())
            .contains("Portátil").contains("usada el").doesNotContain("Confirma tu contraseña");

        // Recién entrado con passkey no hace falta la contraseña para añadir otra
        SoftwareAuthenticator second = new SoftwareAuthenticator(HOST, ORIGIN);
        MockHttpServletResponse options = startRegistration(session, null);
        assertThat(options.getStatus()).isEqualTo(200);
        assertThat(finishRegistration(session, second.create(challengeOf(options))).getStatus()).isEqualTo(200);
        assertThat(principal(passkeyLogin(second)).getId()).isEqualTo(admin.getId());
    }

    @Test
    void rejectsPhishingMissingVerificationReplayAndMissingCsrf() throws Exception {
        activate("editor");
        MockHttpSession owner = passwordLogin("editor");

        device.userVerified = false;
        assertThat(finishRegistration(owner, device.create(challengeOf(startRegistration(owner, PASSWORD)))).getStatus())
            .as("alta sin PIN ni biometría").isEqualTo(400);
        device.userVerified = true;
        assertThat(finishRegistration(owner, device.create("AAAA")).getStatus()).as("alta sin solicitud").isEqualTo(400);
        register(owner, device);

        device.origin = "https://panel.example.com.evil.test";
        assertThat(attempt(device)).as("otro dominio").isEqualTo(401);
        device.origin = ORIGIN;
        device.userVerified = false;
        assertThat(attempt(device)).as("sin PIN ni biometría").isEqualTo(401);
        device.userVerified = true;

        MockHttpSession session = new MockHttpSession();
        Map<String, Object> assertion = device.get(challenge(session));
        assertThat(sendAssertion(session, assertion).getStatus()).isEqualTo(200);
        assertThat(sendAssertion(session, assertion).getStatus()).as("respuesta repetida").isEqualTo(401);
        MockHttpSession other = new MockHttpSession();
        challenge(other);
        assertThat(sendAssertion(other, assertion).getStatus()).as("respuesta de otra sesión").isEqualTo(401);
        assertThat(mockMvc.perform(json(post("/login/webauthn"), new MockHttpSession(), assertion))
            .andReturn().getResponse().getStatus()).as("sin CSRF").isEqualTo(403);
    }

    @Test
    void onlyActiveAccountsEnterAndTheSessionLimitApplies() throws Exception {
        User viewer = activate("viewer");
        register(passwordLogin("viewer"), device);

        MockHttpSession first = passkeyLogin(device);
        for (int i = 0; i < 3; i++) passkeyLogin(device);
        assertThat(page("/admin/profile", first).getRedirectedUrl()).as("RULE-SESSION-001").isEqualTo("/login?expired");

        for (User.UserStatus status : new User.UserStatus[] {User.UserStatus.INACTIVE, User.UserStatus.LOCKED}) {
            User stored = userRepository.findById(viewer.getId()).orElseThrow();
            stored.setStatus(status);
            userRepository.save(stored);
            assertThat(attempt(device)).as(status.name()).isEqualTo(401);
        }
    }

    @Test
    void sameUsernameInAnotherInstanceIsAnotherAccount() throws Exception {
        User editor = activate("editor");
        register(passwordLogin("editor"), device);
        UUID instance = UUID.randomUUID();
        UUID twin = UUID.randomUUID();
        copyRow("instances", editor.getInstance().getId(), instance, Map.of("domain", "otra.example.com"));
        copyRow("users", editor.getId(), twin, Map.of("instance_id", instance, "email", "otro@example.com"));
        try {
            assertThat(principal(passkeyLogin(device)).getId()).isEqualTo(editor.getId());
            jdbcTemplate.update("UPDATE user_passkeys SET user_id = ?, instance_id = ?", twin, instance);
            assertThat(principal(passkeyLogin(device)).getId()).isEqualTo(twin);
            jdbcTemplate.update("UPDATE user_passkeys SET instance_id = ?", editor.getInstance().getId());
            assertThat(attempt(device)).as("credencial y cuenta de instancias distintas").isEqualTo(401);
        } finally {
            jdbcTemplate.update("DELETE FROM users WHERE id = ?", twin);
            jdbcTemplate.update("DELETE FROM instances WHERE id = ?", instance);
        }
    }

    @Test
    void ownersRemoveOnlyTheirPasskeysAndAttemptsAreLimited() throws Exception {
        activate("editor");
        activate("viewer");
        MockHttpSession owner = passwordLogin("editor");
        register(owner, device);
        String id = jdbcTemplate.queryForObject("SELECT id::text FROM user_passkeys", String.class);
        String path = "/admin/profile/passkeys/" + id + "/delete";

        mockMvc.perform(post(path).with(csrf()).session(passwordLogin("viewer")));
        assertThat(attempt(device)).as("otro usuario no puede quitarla").isEqualTo(200);
        mockMvc.perform(post(path).with(csrf()).session(owner));
        assertThat(attempt(device)).as("quitada por su dueño").isEqualTo(401);

        for (int i = 0; i < 5; i++) assertThat(startRegistration(owner, "mala").getStatus()).isEqualTo(400);
        assertThat(startRegistration(owner, PASSWORD).getContentAsString()).contains("Demasiados intentos");
        mockMvc.perform(from(post("/admin/profile/change-password")).with(csrf()).session(owner)
            .param("currentPassword", PASSWORD).param("newPassword", "Otra-Clave#2026x").param("confirmPassword", "Otra-Clave#2026x"));
        assertThat(passwordEncoder.matches(PASSWORD, userRepository.findByUsername("editor").orElseThrow().getPasswordHash()))
            .as("el cambio de contraseña comparte el límite").isTrue();

        int status = 0;
        for (int i = 0; i < 31; i++) status = mockMvc.perform(from(post(URI.create("/%77ebauthn/authenticate/options"))).with(csrf()))
            .andReturn().getResponse().getStatus();
        assertThat(status).isEqualTo(429);
    }

    /** Dos peticiones simultáneas pueden dejar en la sesión la cuenta de una y el estado de otra. */
    @Test
    void mixingTwoLoginsNeverSkipsTheMfaCode() throws Exception {
        activate("editor");
        register(passwordLogin("editor"), device);
        User victim = activate("viewer");
        String[] codes = mfaService.setupMfa(victim.getId(), "viewer").backupCodes();
        MfaSecret secret = mfaSecretRepository.findByUserId(victim.getId()).orElseThrow();
        secret.enable();
        mfaSecretRepository.save(secret);
        try {
            MockHttpSession session = new MockHttpSession();
            String challenge = challenge(session);
            assertThat(passwordStep(session, "viewer")).isEqualTo("/login/mfa");
            assertThat(page("/admin/profile", session).getRedirectedUrl()).isEqualTo("/login/mfa");
            Object victimContext = session.getAttribute("SPRING_SECURITY_CONTEXT");

            assertThat(sendAssertion(session, device.get(challenge)).getStatus()).isEqualTo(200);
            session.setAttribute("SPRING_SECURITY_CONTEXT", victimContext);
            assertThat(page("/admin/profile", session).getRedirectedUrl()).as("estado de otra cuenta").endsWith("/login");

            MockHttpSession recreated = new MockHttpSession();
            recreated.setAttribute("SPRING_SECURITY_CONTEXT", victimContext);
            assertThat(page("/admin/profile", recreated).getRedirectedUrl()).as("sesión recreada tras salir").endsWith("/login");

            MockHttpSession complete = new MockHttpSession();
            passwordStep(complete, "viewer");
            assertThat(mockMvc.perform(from(post("/login/mfa")).with(csrf()).session(complete).param("code", codes[0]))
                .andReturn().getResponse().getRedirectedUrl()).isEqualTo("/inicio");
            assertThat(page("/admin/profile", complete).getStatus()).as("con el código sí entra").isEqualTo(200);
        } finally {
            mfaSecretRepository.deleteById(secret.getId());
        }
    }

    @Test
    void administratorsCutAccessByResettingOrReactivating() throws Exception {
        SoftwareAuthenticator adminDevice = new SoftwareAuthenticator(HOST, ORIGIN);
        MockHttpSession adminSession = adminSession(adminDevice);
        User editor = activate("editor");

        register(passwordLogin("editor"), device);
        manage(adminSession, "/admin/users/" + editor.getId() + "/deactivate");
        assertThat(attempt(device)).isEqualTo(401);
        manage(adminSession, "/admin/users/" + editor.getId() + "/activate");
        assertThat(userRepository.findById(editor.getId()).orElseThrow().getStatus()).isEqualTo(User.UserStatus.ACTIVE);
        assertThat(attempt(device)).as("cuenta reactivada").isEqualTo(401);

        SoftwareAuthenticator second = new SoftwareAuthenticator(HOST, ORIGIN);
        register(passwordLogin("editor"), second);
        assertThat(attempt(second)).isEqualTo(200);
        manage(adminSession, "/admin/users/" + editor.getId(), "newPassword", "Nueva-Clave#2026x");
        assertThat(attempt(second)).as("contraseña puesta por un administrador").isEqualTo(401);
        assertThat(attempt(adminDevice)).as("las de otras cuentas siguen").isEqualTo(200);
    }

    @Test
    void administratorsSeeAndRemoveOnePasskey() throws Exception {
        activate("editor");
        register(passwordLogin("editor"), device);
        SoftwareAuthenticator kept = new SoftwareAuthenticator(HOST, ORIGIN);
        register(passwordLogin("editor"), kept);
        User editor = userRepository.findByUsername("editor").orElseThrow();
        UUID lost = jdbcTemplate.queryForObject("SELECT id FROM user_passkeys ORDER BY created_at LIMIT 1", UUID.class);
        String remove = "/admin/users/" + editor.getId() + "/passkeys/" + lost + "/delete";

        mockMvc.perform(from(post(remove)).with(csrf()).session(passwordLogin("editor")));
        assertThat(attempt(device)).as("sin permiso no se quita").isEqualTo(200);

        MockHttpSession admin = adminSession(new SoftwareAuthenticator(HOST, ORIGIN));
        assertThat(page("/admin/users/" + editor.getId() + "/edit", admin).getContentAsString()).contains(remove);
        mockMvc.perform(from(post(remove)).with(csrf()).session(admin));
        assertThat(attempt(device)).isEqualTo(401);
        assertThat(attempt(kept)).isEqualTo(200);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM user_passkeys WHERE user_id = ?", Integer.class, editor.getId())).isEqualTo(1);
    }

    /** RULE-SESSION-005 en el panel y en la API. */
    @Test
    void passwordChangeClosesEveryOtherSession() throws Exception {
        User editor = activate("editor");
        MockHttpSession mine = passwordLogin("editor");
        MockHttpSession other = passwordLogin("editor");
        String access = jwtService.generateAccessToken(editor);
        String refresh = jwtService.generateRefreshToken(editor);
        assertThat(apiStatus(access)).isNotIn(401, 403);

        String changed = "Otra-Clave#2026x";
        mockMvc.perform(from(post("/admin/profile/change-password")).with(csrf()).session(mine)
            .param("currentPassword", PASSWORD).param("newPassword", changed).param("confirmPassword", changed));

        assertThat(page("/admin/profile", mine).getStatus()).as("la sesión que la cambió").isEqualTo(200);
        assertThat(page("/admin/profile", other).getRedirectedUrl()).endsWith("/login");
        assertThat(apiStatus(access)).isIn(401, 403);
        assertThat(authService.refreshToken(refresh).getStatus()).isEqualTo("ERROR");
        User updated = userRepository.findById(editor.getId()).orElseThrow();
        assertThat(apiStatus(jwtService.generateAccessToken(updated))).as("token nuevo").isNotIn(401, 403);
        assertThat(authService.refreshToken(jwtService.generateRefreshToken(updated)).getStatus()).isEqualTo("SUCCESS");
    }

    private int apiStatus(String token) throws Exception {
        return mockMvc.perform(from(get("/api/v1/auth/sessions")).header("Authorization", "Bearer " + token))
            .andReturn().getResponse().getStatus();
    }

    @Test
    void neverMoreThanTenPasskeys() throws Exception {
        activate("editor");
        MockHttpSession owner = passwordLogin("editor");
        MockHttpSession other = passwordLogin("editor");
        for (int i = 0; i < 9; i++) register(owner, new SoftwareAuthenticator(HOST, ORIGIN));
        String pending = challengeOf(startRegistration(other, PASSWORD));
        register(owner, device);
        assertThat(finishRegistration(other, new SoftwareAuthenticator(HOST, ORIGIN).create(pending)).getContentAsString())
            .contains("Ya tienes 10 passkeys");
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM user_passkeys", Integer.class)).isEqualTo(10);
    }

    @Test
    void loginOffersPasskeysOnlyOnThePanelDomain() throws Exception {
        assertThat(mockMvc.perform(from(get("/login"))).andReturn().getResponse().getContentAsString())
            .contains("Entrar con passkey");
        assertThat(mockMvc.perform(get("/login")).andReturn().getResponse().getContentAsString())
            .doesNotContain("Entrar con passkey");
    }

    private User activate(String username) {
        User user = userRepository.findByUsername(username).orElseThrow();
        user.setPasswordHash(passwordEncoder.encode(PASSWORD));
        user.setStatus(User.UserStatus.ACTIVE);
        return userRepository.save(user);
    }

    private void copyRow(String table, UUID source, UUID target, Map<String, Object> changes) {
        Map<String, Object> row = jdbcTemplate.queryForMap("SELECT * FROM " + table + " WHERE id = ?", source);
        row.put("id", target);
        row.putAll(changes);
        jdbcTemplate.update("INSERT INTO " + table + " (" + String.join(",", row.keySet()) + ") VALUES ("
            + String.join(",", row.keySet().stream().map(column -> "?").toList()) + ")", row.values().toArray());
    }

    /** Un superadministrador con MFA configurado, como exige el panel. */
    private MockHttpSession adminSession(SoftwareAuthenticator adminDevice) throws Exception {
        User admin = activate("superadmin");
        mfaSecretRepository.findByUserId(admin.getId()).ifPresent(old -> mfaSecretRepository.deleteById(old.getId()));
        mfaService.setupMfa(admin.getId(), "superadmin");
        MfaSecret secret = mfaSecretRepository.findByUserId(admin.getId()).orElseThrow();
        register(passwordLogin("superadmin"), adminDevice);
        secret.enable();
        mfaSecretRepository.save(secret);
        return passkeyLogin(adminDevice);
    }

    private void manage(MockHttpSession session, String path, String... params) throws Exception {
        MockHttpServletRequestBuilder request = from(post(path)).with(csrf()).session(session);
        for (int i = 0; i < params.length; i += 2) request.param(params[i], params[i + 1]);
        assertThat(mockMvc.perform(request).andReturn().getResponse().getRedirectedUrl()).isEqualTo("/admin/users");
    }

    private String passwordStep(MockHttpSession session, String username) throws Exception {
        return mockMvc.perform(from(post("/login")).with(csrf()).session(session)
            .param("username", username).param("password", PASSWORD)).andReturn().getResponse().getRedirectedUrl();
    }

    private MockHttpSession passwordLogin(String username) throws Exception {
        MockHttpSession session = new MockHttpSession();
        assertThat(passwordStep(session, username)).isEqualTo("/inicio");
        return session;
    }

    private void register(MockHttpSession session, SoftwareAuthenticator authenticator) throws Exception {
        MockHttpServletResponse options = startRegistration(session, PASSWORD);
        assertThat(options.getStatus()).as(options.getContentAsString()).isEqualTo(200);
        MockHttpServletResponse done = finishRegistration(session, authenticator.create(challengeOf(options)));
        assertThat(done.getStatus()).as(done.getContentAsString()).isEqualTo(200);
    }

    private MockHttpServletResponse startRegistration(MockHttpSession session, String password) throws Exception {
        Map<String, Object> body = password == null ? Map.of("label", "Portátil")
            : Map.of("label", "Portátil", "password", password);
        return mockMvc.perform(json(post("/admin/profile/passkeys/options"), session, body).with(csrf()))
            .andReturn().getResponse();
    }

    private MockHttpServletResponse finishRegistration(MockHttpSession session, Map<String, Object> credential) throws Exception {
        return mockMvc.perform(json(post("/admin/profile/passkeys"), session, credential).with(csrf())).andReturn().getResponse();
    }

    private String challenge(MockHttpSession session) throws Exception {
        return challengeOf(mockMvc.perform(from(post("/webauthn/authenticate/options")).with(csrf()).session(session))
            .andReturn().getResponse());
    }

    private String challengeOf(MockHttpServletResponse response) throws Exception {
        return objectMapper.readTree(response.getContentAsString()).path("challenge").asString("");
    }

    private MockHttpServletResponse sendAssertion(MockHttpSession session, Map<String, Object> assertion) throws Exception {
        return mockMvc.perform(json(post("/login/webauthn"), session, assertion).with(csrf())).andReturn().getResponse();
    }

    private int attempt(SoftwareAuthenticator authenticator) throws Exception {
        MockHttpSession session = new MockHttpSession();
        return sendAssertion(session, authenticator.get(challenge(session))).getStatus();
    }

    private MockHttpSession passkeyLogin(SoftwareAuthenticator authenticator) throws Exception {
        MockHttpSession session = new MockHttpSession();
        assertThat(sendAssertion(session, authenticator.get(challenge(session))).getStatus()).isEqualTo(200);
        return session;
    }

    private MockHttpServletResponse page(String path, MockHttpSession session) throws Exception {
        return mockMvc.perform(from(get(path)).session(session)).andReturn().getResponse();
    }

    private static User principal(MockHttpSession session) {
        return (User) ((SecurityContext) session.getAttribute("SPRING_SECURITY_CONTEXT")).getAuthentication().getPrincipal();
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, MockHttpSession session,
                                               Map<String, Object> body) {
        return from(request).session(session).contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(body));
    }

    private MockHttpServletRequestBuilder from(MockHttpServletRequestBuilder request) {
        return request.with(raw -> {
            raw.setServerName(HOST);
            raw.setRemoteAddr(ip);
            // Como la cookie de un navegador: sin esto Spring no ve una sesión previa que renovar
            if (raw.getSession(false) != null) raw.setRequestedSessionId(raw.getSession(false).getId());
            return raw;
        });
    }
}
