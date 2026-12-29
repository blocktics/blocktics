package io.blocktics.auth.service;

import io.blocktics.auth.domain.Role;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class AuthServiceTest {

    private UserRepository userRepository;
    private PasswordEncoder passwordEncoder;
    private JwtService jwtService;
    private PasswordPolicyService passwordPolicyService;
    private TokenBlacklistService blacklistService;
    private SecurityAuditService auditService;
    private LoginAttemptService loginAttemptService;
    private SessionManagementService sessionService;
    private UserRateLimitService rateLimitService;
    private SecurityAlertService alertService;
    private MfaService mfaService;
    private MfaChallengeService challengeService;
    private DefaultAccountPolicy defaultAccountPolicy;
    private AuthService service;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        jwtService = mock(JwtService.class);
        passwordPolicyService = mock(PasswordPolicyService.class);
        blacklistService = mock(TokenBlacklistService.class);
        auditService = mock(SecurityAuditService.class);
        loginAttemptService = mock(LoginAttemptService.class);
        sessionService = mock(SessionManagementService.class);
        rateLimitService = mock(UserRateLimitService.class);
        alertService = mock(SecurityAlertService.class);
        mfaService = mock(MfaService.class);
        challengeService = mock(MfaChallengeService.class);
        defaultAccountPolicy = mock(DefaultAccountPolicy.class);
        service = new AuthService(userRepository, passwordEncoder, jwtService, passwordPolicyService,
            blacklistService, auditService, loginAttemptService, sessionService, rateLimitService,
            alertService, mfaService, challengeService, defaultAccountPolicy);
        when(rateLimitService.isAllowed(anyString(), anyString(), anyString(), anyString())).thenReturn(true);
    }

    @Test
    void shouldRejectUnknownUserWithoutRevealingWhetherUsernameExists() {
        when(userRepository.findByUsername("ana")).thenReturn(Optional.empty());
        when(userRepository.findByEmail("ana")).thenReturn(Optional.empty());

        AuthService.LoginResponse response = service.authenticate("ana", "wrong", "10.0.0.1", "JUnit");

        assertThat(response.getStatus()).isEqualTo("ERROR");
        assertThat(response.getMessage()).isEqualTo("Credenciales inválidas");
        verify(loginAttemptService).recordFailedAttempt("ana", "10.0.0.1", "JUnit");
    }

    @Test
    void shouldStopLoginWhenAccountIsLocked() {
        when(loginAttemptService.isAccountLocked("ana")).thenReturn(true);
        when(loginAttemptService.getAttemptInfo("ana")).thenReturn(Optional.empty());

        AuthService.LoginResponse response = service.authenticate("ana", "password", "10.0.0.1", "JUnit");

        assertThat(response.getStatus()).isEqualTo("ERROR");
        assertThat(response.getMessage()).contains("Cuenta bloqueada");
        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @Test
    void shouldReturnMfaRequiredBeforeIssuingTokensForAdmin() {
        User user = activeUser();
        user.setRoles(java.util.List.of(Role.builder().name("ADMIN").description("Admin").level(100).build()));
        when(userRepository.findByUsername("ana")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("correct", user.getPassword())).thenReturn(true);
        when(mfaService.isMfaRequired(eq(user.getId()), any(String[].class)))
            .thenReturn(new MfaService.MfaRequirementStatus(true, "admin", true, "ADMIN"));
        when(challengeService.issue(user.getId())).thenReturn("reto");

        AuthService.LoginResponse response = service.authenticate("ana", "correct", "10.0.0.1", "JUnit");

        assertThat(response.getStatus()).isEqualTo("MFA_REQUIRED");
        assertThat(response.getUserInfo().role()).isEqualTo("MFA_PENDING");
        assertThat(response.getMfaToken()).isEqualTo("reto");
        verify(jwtService, never()).generateAccessToken(any(), any());
        verify(sessionService, never()).createSession(any(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void publishedPasswordCannotLogInThroughTheApi() {
        User user = activeUser();
        when(userRepository.findByUsername("ana")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("publicada", user.getPassword())).thenReturn(true);
        when(defaultAccountPolicy.mustChangePassword(user)).thenReturn(true);

        assertThat(service.authenticate("ana", "publicada", "10.0.0.1", "JUnit").getStatus()).isEqualTo("ERROR");
        verifyNoInteractions(jwtService);
    }

    @Test
    void adminWithoutMfaCannotLogInOrRefreshThroughTheApi() {
        User user = activeUser();
        when(userRepository.findByUsername("ana")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("correct", user.getPassword())).thenReturn(true);
        when(mfaService.mustSetUpMfa(eq(user.getId()), any(String[].class))).thenReturn(true);

        assertThat(service.authenticate("ana", "correct", "10.0.0.1", "JUnit").getMessage()).contains("configurar MFA");

        UUID instanceId = UUID.randomUUID();
        when(jwtService.isRefreshTokenValid("refresh")).thenReturn(true);
        when(jwtService.extractSubject("refresh")).thenReturn(user.getId().toString());
        when(jwtService.extractInstanceId("refresh")).thenReturn(instanceId.toString());
        when(userRepository.findByIdAndInstanceId(user.getId(), instanceId)).thenReturn(Optional.of(user));
        assertThat(service.refreshToken("refresh").getStatus()).isEqualTo("ERROR");
        verify(jwtService, never()).generateAccessToken(any(), any());
    }

    @Test
    void mfaCodeAloneDoesNotOpenASession() {
        when(challengeService.findUser(any())).thenReturn(Optional.empty());

        assertThat(service.authenticateMfa(null, "123456", null, "10.0.0.1", "JUnit").getStatus()).isEqualTo("ERROR");
        assertThat(service.authenticateMfa("inventado", "123456", null, "10.0.0.1", "JUnit").getStatus()).isEqualTo("ERROR");

        verifyNoInteractions(mfaService, jwtService);
    }

    @Test
    void mfaChallengeSurvivesAWrongCodeButOpensOnlyOneSession() {
        User user = activeUser();
        when(challengeService.findUser("reto")).thenReturn(Optional.of(user.getId()));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(mfaService.verifyMfaCode(user.getId(), "malo", null, "10.0.0.1", "JUnit")).thenReturn(false);
        when(mfaService.verifyMfaCode(user.getId(), "bueno", null, "10.0.0.1", "JUnit")).thenReturn(true);
        when(challengeService.consume("reto")).thenReturn(true, false);

        assertThat(service.authenticateMfa("reto", "malo", null, "10.0.0.1", "JUnit").getStatus()).isEqualTo("ERROR");
        verify(challengeService, never()).consume(any());
        assertThat(service.authenticateMfa("reto", "bueno", null, "10.0.0.1", "JUnit").getStatus()).isEqualTo("SUCCESS");
        assertThat(service.authenticateMfa("reto", "bueno", null, "10.0.0.1", "JUnit").getStatus()).isEqualTo("ERROR");
        verify(jwtService, times(1)).generateAccessToken(eq(user), any());
    }

    @Test
    void mfaRejectsAnAccountDisabledAfterThePassword() {
        User user = activeUser();
        user.setStatus(User.UserStatus.INACTIVE);
        when(challengeService.findUser("reto")).thenReturn(Optional.of(user.getId()));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        assertThat(service.authenticateMfa("reto", "bueno", null, "10.0.0.1", "JUnit").getStatus()).isEqualTo("ERROR");
        verifyNoInteractions(mfaService, jwtService);
    }

    @Test
    void refreshTokenWorksOnceAndOnlyForActiveAccounts() {
        User user = activeUser();
        when(jwtService.matchesCredential("refresh", user)).thenReturn(true);
        UUID instanceId = UUID.randomUUID();
        when(jwtService.isRefreshTokenValid("refresh")).thenReturn(true);
        when(jwtService.extractSubject("refresh")).thenReturn(user.getId().toString());
        when(jwtService.extractInstanceId("refresh")).thenReturn(instanceId.toString());
        when(jwtService.extractJti("refresh")).thenReturn("jti");
        when(jwtService.getRemainingExpirationTime("refresh")).thenReturn(1000L);
        when(userRepository.findByIdAndInstanceId(user.getId(), instanceId)).thenReturn(Optional.of(user));
        when(blacklistService.revokeOnce("jti", 1000L)).thenReturn(true, false);

        assertThat(service.refreshToken("refresh").getStatus()).isEqualTo("SUCCESS");
        assertThat(service.refreshToken("refresh").getStatus()).isEqualTo("ERROR");
        user.setStatus(User.UserStatus.INACTIVE);
        assertThat(service.refreshToken("refresh").getStatus()).isEqualTo("ERROR");
        verify(jwtService, times(1)).generateAccessToken(eq(user), any());
    }

    private User activeUser() {
        return User.builder().id(UUID.randomUUID()).username("ana").email("ana@example.com")
            .passwordHash("encoded").firstName("Ana").lastName("García")
            .status(User.UserStatus.ACTIVE).build();
    }
}
