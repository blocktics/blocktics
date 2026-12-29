package io.blocktics.auth.controller;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import io.blocktics.auth.config.JwtConfig;
import io.blocktics.auth.config.SigningKeyStore;
import io.blocktics.auth.domain.Instance;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.service.JwtService;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class JwksControllerTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private KeyPair activePair;
    private KeyPair previousPair;
    private SigningKeyStore store;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() throws Exception {
        activePair = generateRsaKeyPair();
        previousPair = generateRsaKeyPair();
        JwtConfig config = jwtConfig();
        Map<String, String> previous = new LinkedHashMap<>();
        previous.put("rsa-2025-12", Base64.getEncoder().encodeToString(previousPair.getPublic().getEncoded()));
        config.setPreviousPublicKeys(previous);
        store = new SigningKeyStore(config, "", "",
            encode(activePair.getPrivate()), encode(activePair.getPublic()));
        mockMvc = MockMvcBuilders.standaloneSetup(new JwksController(store)).build();
    }

    @Test
    void shouldPublishOnlyActiveAndPreviousPublicRsaKeys() throws Exception {
        String json = mockMvc.perform(get("/.well-known/jwks.json"))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "public, max-age=300, must-revalidate"))
            .andExpect(header().exists("ETag"))
            .andReturn().getResponse().getContentAsString();

        JsonNode root = objectMapper.readTree(json);
        assertThat(root.get("keys")).hasSize(2);
        assertThat(root.toString()).doesNotContain(encode(activePair.getPrivate()));
        assertThat(root.toString()).doesNotContain(encode(previousPair.getPrivate()));
        assertThat(root.toString()).doesNotContain("instanceId").doesNotContain("email")
            .doesNotContain("secret").doesNotContain("password").doesNotContain("/secret");

        for (JsonNode key : root.get("keys")) {
            assertThat(key.size()).isEqualTo(6);
            assertThat(key.get("kty").asString()).isEqualTo("RSA");
            assertThat(key.get("alg").asString()).isEqualTo("RS256");
            assertThat(key.get("use").asString()).isEqualTo("sig");
            assertThat(key.get("n").asString()).isNotBlank();
            assertThat(key.get("e").asString()).isNotBlank();
        }
        assertThat(root.toString()).contains("rsa-2026-01", "rsa-2025-12");
    }

    @Test
    void shouldReturn304ForStableEtag() throws Exception {
        var first = mockMvc.perform(get("/.well-known/jwks.json")).andReturn().getResponse();
        var second = mockMvc.perform(get("/.well-known/jwks.json")
                .header("If-None-Match", first.getHeader("ETag")))
            .andExpect(status().isNotModified())
            .andExpect(header().string("ETag", first.getHeader("ETag")))
            .andExpect(header().string("Cache-Control", "public, max-age=300, must-revalidate"))
            .andReturn().getResponse();

        assertThat(first.getHeader("ETag")).isEqualTo(second.getHeader("ETag"));
        assertThat(second.getContentAsByteArray()).isEmpty();
    }

    @Test
    void shouldPublishPreparedKeyAndChangeEtagBeforeActivation() throws Exception {
        String before = mockMvc.perform(get("/.well-known/jwks.json"))
            .andReturn().getResponse().getHeader("ETag");
        KeyPair prepared = generateRsaKeyPair();
        store.prepare("rsa-prepared", prepared.getPrivate(), prepared.getPublic());

        var response = mockMvc.perform(get("/.well-known/jwks.json"))
            .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(response.getHeader("ETag")).isNotEqualTo(before);
        assertThat(response.getContentAsString()).contains("rsa-prepared");
        assertThat(store.activeKid()).isEqualTo("rsa-2026-01");
    }

    @Test
    void shouldVerifyRealIssuedJwtWithKeyObtainedFromJwks() throws Exception {
        var blacklist = mock(io.blocktics.auth.service.TokenBlacklistService.class);
        when(blacklist.isJtiBlacklisted(org.mockito.ArgumentMatchers.anyString())).thenReturn(false);
        JwtService jwtService = new JwtService(jwtConfig(), store, blacklist);
        User user = User.builder().id(UUID.randomUUID()).username("external-user")
            .email("pii@example.test").passwordHash("not-published")
            .status(User.UserStatus.ACTIVE)
            .instance(Instance.builder().id(UUID.randomUUID()).domain("tenant.test").build()).build();
        String token = jwtService.generateAccessToken(user);

        JsonNode jwks = objectMapper.readTree(mockMvc.perform(get("/.well-known/jwks.json"))
            .andReturn().getResponse().getContentAsString());
        JsonNode key = null;
        for (JsonNode candidate : jwks.get("keys")) {
            if ("rsa-2026-01".equals(candidate.get("kid").asString())) key = candidate;
        }
        assertThat(key).isNotNull();
        RSAPublicKey publicKey = decodeJwk(key);
        assertThat(Jwts.parser().verifyWith(publicKey).build().parseSignedClaims(token)
            .getHeader().getKeyId()).isEqualTo("rsa-2026-01");
        assertThat(key.get("kid").asString()).isEqualTo("rsa-2026-01");
    }

    @Test
    void shouldRejectInvalidKeyConfigurationBeforePublishing() throws Exception {
        JwtConfig config = jwtConfig();
        assertThatThrownBy(() -> new SigningKeyStore(config, "", "", "invalid", "invalid"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("clave privada");
    }

    private JwtConfig jwtConfig() {
        JwtConfig config = new JwtConfig();
        config.setIssuer("https://auth.test");
        config.setAudience("blocktics-external");
        config.setActiveKid("rsa-2026-01");
        config.setAccessTtl(Duration.ofMinutes(5));
        config.setRefreshTtl(Duration.ofDays(1));
        return config;
    }

    private KeyPair generateRsaKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    private String encode(java.security.Key key) {
        return Base64.getEncoder().encodeToString(key.getEncoded());
    }

    private RSAPublicKey decodeJwk(JsonNode key) throws Exception {
        byte[] encoded = Base64.getUrlDecoder().decode(key.get("n").asString());
        byte[] exponent = Base64.getUrlDecoder().decode(key.get("e").asString());
        java.math.BigInteger modulus = new java.math.BigInteger(1, encoded);
        java.math.BigInteger publicExponent = new java.math.BigInteger(1, exponent);
        return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(
            new java.security.spec.RSAPublicKeySpec(modulus, publicExponent));
    }
}
