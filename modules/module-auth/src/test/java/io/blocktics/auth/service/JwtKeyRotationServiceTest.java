package io.blocktics.auth.service;

import io.blocktics.auth.config.JwtConfig;
import io.blocktics.auth.config.SigningKeyStore;
import io.blocktics.auth.domain.Instance;
import io.blocktics.auth.domain.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JwtKeyRotationServiceTest {
    private static final Instant START = Instant.parse("2026-08-01T00:00:00Z");
    private MutableClock clock;
    private JwtConfig config;
    private SigningKeyStore store;
    private JwtKeyRotationService rotation;
    private JwtService jwt;
    private KeyPair oldPair;
    private KeyPair newPair;

    @BeforeEach
    void setUp() throws Exception {
        clock = new MutableClock(START);
        oldPair = rsa();
        newPair = rsa();
        config = new JwtConfig();
        config.setIssuer("https://auth.test");
        config.setAudience("blocktics-external");
        config.setActiveKid("rsa-old");
        config.setAccessTtl(Duration.ofMinutes(5));
        config.setRefreshTtl(Duration.ofHours(1));
        config.setDeploymentWindow(Duration.ofMinutes(1));
        store = new SigningKeyStore(config, "", "", encoded(oldPair.getPrivate()), encoded(oldPair.getPublic()), clock);
        rotation = new JwtKeyRotationService(store, config, clock);
        TokenBlacklistService blacklist = mock(TokenBlacklistService.class);
        when(blacklist.isJtiBlacklisted(anyString())).thenReturn(false);
        jwt = new JwtService(config, store, blacklist, clock);
    }

    @Test
    void shouldPrepareAndPublishNewPublicKeyWithoutChangingSigner() {
        rotation.prepare("rsa-new", newPair.getPrivate(), newPair.getPublic());

        assertThat(store.publicKeys()).containsKeys("rsa-old", "rsa-new");
        assertThat(store.activeKid()).isEqualTo("rsa-old");
        assertThat(store.publicKeys().values()).allMatch(key -> key.getEncoded() != null);
    }

    @Test
    void shouldActivateNewKidAndIssueWithIt() {
        rotation.prepare("rsa-new", newPair.getPrivate(), newPair.getPublic());
        rotation.activate("rsa-new");

        assertThat(store.activeKid()).isEqualTo("rsa-new");
        assertThat(jwt.generateAccessToken(user())).startsWith("ey");
    }

    @Test
    void shouldValidateOldAndNewTokensDuringZeroDowntimeRotation() {
        String oldToken = jwt.generateAccessToken(user());
        rotation.prepare("rsa-new", newPair.getPrivate(), newPair.getPublic());
        rotation.activate("rsa-new");
        String newToken = jwt.generateAccessToken(user());

        assertThat(jwt.isTokenValid(oldToken)).isTrue();
        assertThat(jwt.isTokenValid(newToken)).isTrue();
    }

    @Test
    void shouldRejectPrematureRetirementAndAllowItAfterWindow() {
        rotation.prepare("rsa-new", newPair.getPrivate(), newPair.getPublic());
        rotation.activate("rsa-new");

        assertThatThrownBy(() -> rotation.retire("rsa-old"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("ventana");

        clock.advance(Duration.ofHours(1).plusSeconds(30).plusMinutes(1));
        rotation.retire("rsa-old");
        assertThat(store.publicKeys()).doesNotContainKey("rsa-old");
    }

    @Test
    void shouldRollbackToPreviousSigningKid() {
        rotation.prepare("rsa-new", newPair.getPrivate(), newPair.getPublic());
        rotation.activate("rsa-new");
        rotation.rollback("rsa-old");

        assertThat(store.activeKid()).isEqualTo("rsa-old");
        User rollbackUser = user();
        String token = jwt.generateAccessToken(rollbackUser);
        assertThat(jwt.extractAllClaims(token).getSubject()).isEqualTo(rollbackUser.getId().toString());
    }

    @Test
    void shouldNeverExposePrivateKeyThroughPublicKeySet() {
        rotation.prepare("rsa-new", newPair.getPrivate(), newPair.getPublic());

        assertThat(store.publicKeys().values())
            .allMatch(key -> !(key instanceof java.security.interfaces.RSAPrivateKey));
    }

    @Test
    void shouldRejectRollbackToPublicOnlyHistoricalKey() throws Exception {
        JwtConfig historical = config;
        historical.setPreviousPublicKeys(java.util.Map.of(
            "rsa-history", encoded(rsa().getPublic())));
        SigningKeyStore publicOnly = new SigningKeyStore(historical, "", "",
            encoded(oldPair.getPrivate()), encoded(oldPair.getPublic()), clock);
        JwtKeyRotationService service = new JwtKeyRotationService(publicOnly, historical, clock);

        assertThatThrownBy(() -> service.rollback("rsa-history"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("privada");
    }

    private User user() {
        return User.builder().id(UUID.randomUUID()).username("ana").email("ana@example.test")
            .passwordHash("hash").status(User.UserStatus.ACTIVE)
            .instance(Instance.builder().id(UUID.randomUUID()).domain("tenant.test").build()).build();
    }

    private static KeyPair rsa() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    private static String encoded(java.security.Key key) {
        return Base64.getEncoder().encodeToString(key.getEncoded());
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) { this.instant = instant; }
        private void advance(Duration duration) { instant = instant.plus(duration); }
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return instant; }
    }
}
