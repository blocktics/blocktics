package io.blocktics.auth.service;

import io.blocktics.auth.config.MfaConfig;
import io.blocktics.auth.domain.MfaSecret;
import io.blocktics.auth.repository.MfaSecretRepository;
import io.blocktics.auth.repository.TrustedDeviceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class MfaServiceTest {

    private MfaSecretRepository repository;
    private TrustedDeviceRepository trustedDeviceRepository;
    private SecurityAuditService auditService;
    private MfaConfig config;
    private MfaAccountLabel label;
    private MfaService service;
    private UUID userId;
    private AtomicReference<MfaSecret> storedSecret;

    @BeforeEach
    void setUp() {
        repository = mock(MfaSecretRepository.class);
        trustedDeviceRepository = mock(TrustedDeviceRepository.class);
        auditService = mock(SecurityAuditService.class);
        config = new MfaConfig();
        label = mock(MfaAccountLabel.class);
        when(label.of(any(), any())).thenReturn(new MfaAccountLabel.Label("BlockTics - Panadería Ana", "ana@ejemplo.org"));
        service = new MfaService(repository, trustedDeviceRepository, auditService, config, label);
        userId = UUID.randomUUID();
        storedSecret = new AtomicReference<>();
        when(repository.findByUserId(userId)).thenAnswer(invocation -> Optional.ofNullable(storedSecret.get()));
        when(repository.save(any(MfaSecret.class))).thenAnswer(invocation -> {
            MfaSecret secret = invocation.getArgument(0);
            storedSecret.set(secret);
            return secret;
        });
        org.springframework.test.util.ReflectionTestUtils.setField(service, "maxMfaFailedAttempts", 5);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "mfaLockoutMinutes", 15);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "timeStepSeconds", 30);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "windowSize", 1);
    }

    @Test
    void shouldCreateSixBackupCodesAndEnableMfaAfterValidBackupCode() {
        MfaService.MfaSetupResponse setup = service.setupMfa(userId, "ana");

        assertThat(setup.secretKey()).isNotBlank();
        assertThat(setup.backupCodes()).hasSize(6);
        assertThat(setup.qrCodeUrl()).startsWith("otpauth://totp/");

        storedSecret.get().setEnabled(true);
        String backupCode = setup.backupCodes()[0];
        assertThat(service.verifyMfaCode(userId, backupCode, "device", "10.0.0.1", "JUnit")).isTrue();
        assertThat(storedSecret.get().getRemainingBackupCodes()).isEqualTo(5);
        assertThat(service.verifyMfaCode(userId, backupCode, "device", "10.0.0.1", "JUnit")).isFalse();
    }

    @Test
    void shouldRequireMfaForConfiguredAdminRole() {
        when(repository.isMfaEnabled(userId)).thenReturn(true);

        MfaService.MfaRequirementStatus result = service.isMfaRequired(userId, new String[]{"ADMIN"});

        assertThat(result.isRequired()).isTrue();
        assertThat(result.forcedRole()).isEqualTo("ADMIN");
    }

    @Test
    void shouldLockMfaAfterFiveInvalidCodes() {
        MfaSecret secret = MfaSecret.builder()
            .userId(userId).username("ana").secretKey("invalid-secret")
            .enabled(true).build();
        storedSecret.set(secret);

        for (int i = 0; i < 5; i++) {
            assertThat(service.verifyMfaCode(userId, "000000", null, "10.0.0.1", "JUnit")).isFalse();
        }

        assertThat(secret.isLocked()).isTrue();
        assertThat(secret.getFailedAttempts()).isEqualTo(5);
    }

    @Test
    void base32MatchesRfc4648VectorsAndRoundTrips() {
        // RFC 4648 §10: BASE32("foobar") = "MZXW6YTBOI======"
        assertThat(MfaService.base32Encode("foobar".getBytes())).isEqualTo("MZXW6YTBOI");
        assertThat(new String(MfaService.base32Decode("MZXW6YTBOI======"))).isEqualTo("foobar");
        byte[] random = new byte[20];
        new java.security.SecureRandom().nextBytes(random);
        assertThat(MfaService.base32Decode(MfaService.base32Encode(random))).isEqualTo(random);
    }

    @Test
    void setupReturnsBase32SecretUsableByAuthenticatorApps() {
        var setup = service.setupMfa(userId, "admin");

        assertThat(setup.secretKey()).matches("[A-Z2-7]{32}");
        assertThat(setup.qrCodeUrl()).contains("secret=" + setup.secretKey());
    }

    @Test
    void qrNamesTheProjectAndTheRealEmail() {
        var setup = service.setupMfa(userId, "admin");

        assertThat(setup.qrCodeUrl())
            .startsWith("otpauth://totp/BlockTics%20-%20Panader%C3%ADa%20Ana:ana%40ejemplo.org?secret=")
            .contains("&issuer=BlockTics%20-%20Panader%C3%ADa%20Ana&");
    }

    @Test
    void apiFollowsThePanelUnlessEnforcementIsTurnedOff() {
        UUID withMfa = UUID.randomUUID();
        UUID withoutMfa = UUID.randomUUID();
        when(repository.isMfaEnabled(withMfa)).thenReturn(true);
        String[] admin = {"ADMIN"};
        String[] editor = {"EDITOR"};

        assertThat(service.isMfaRequired(withMfa, editor).isRequired()).isTrue();
        assertThat(service.mustSetUpMfa(withoutMfa, admin)).isTrue();
        assertThat(service.mustSetUpMfa(withoutMfa, editor)).isFalse();
        assertThat(service.mustSetUpMfa(withMfa, admin)).isFalse();

        config.setEnforceApi(false);
        assertThat(service.isMfaRequired(withMfa, editor).isRequired()).isFalse();
        assertThat(service.isMfaRequired(withMfa, admin).isRequired()).isTrue();
        assertThat(service.mustSetUpMfa(withoutMfa, admin)).isFalse();

        config.setEnforceApi(true);
        config.setEnabled(false);
        assertThat(service.isMfaRequired(withMfa, editor).isRequired()).isFalse();
        assertThat(service.mustSetUpMfa(withoutMfa, admin)).isFalse();
    }
}
