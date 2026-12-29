package io.blocktics.auth.service;

import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.service.PasswordPolicyService.PasswordValidationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final PasswordPolicyService passwordPolicyService;
    private final TokenBlacklistService tokenBlacklistService;
    private final SecurityAuditService securityAuditService;
    private final LoginAttemptService loginAttemptService;
    private final SessionManagementService sessionManagementService;
    private final UserRateLimitService userRateLimitService;
    private final SecurityAlertService securityAlertService;
    private final MfaService mfaService;
    private final MfaChallengeService mfaChallengeService;
    private final DefaultAccountPolicy defaultAccountPolicy;

    public AuthService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       PasswordPolicyService passwordPolicyService,
                       TokenBlacklistService tokenBlacklistService,
                       SecurityAuditService securityAuditService,
                       LoginAttemptService loginAttemptService,
                       SessionManagementService sessionManagementService,
                       UserRateLimitService userRateLimitService,
                       SecurityAlertService securityAlertService,
                       MfaService mfaService,
                       MfaChallengeService mfaChallengeService,
                       DefaultAccountPolicy defaultAccountPolicy) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.passwordPolicyService = passwordPolicyService;
        this.tokenBlacklistService = tokenBlacklistService;
        this.securityAuditService = securityAuditService;
        this.loginAttemptService = loginAttemptService;
        this.sessionManagementService = sessionManagementService;
        this.userRateLimitService = userRateLimitService;
        this.securityAlertService = securityAlertService;
        this.mfaService = mfaService;
        this.mfaChallengeService = mfaChallengeService;
        this.defaultAccountPolicy = defaultAccountPolicy;
    }

    public LoginResponse authenticate(String username, String password, String ipAddress, String userAgent) {
        log.info("Intentando autenticar usuario: {} desde IP: {}", username, ipAddress);

        if (!userRateLimitService.isAllowed(username, "LOGIN", ipAddress, userAgent)) {
            log.warn("Rate limit excedido para usuario: {}", username);
            securityAuditService.logSecurityEvent(
                SecurityAuditService.SecurityEvent.SUSPICIOUS_ACTIVITY,
                username, ipAddress, userAgent,
                Map.of("reason", "RATE_LIMIT_EXCEEDED", "action", "LOGIN"));
            securityAlertService.evaluateAlert(
                SecurityAuditService.SecurityEvent.SUSPICIOUS_ACTIVITY,
                username, ipAddress, userAgent,
                Map.of("attack_type", "RATE_LIMIT_EXCEEDED"));
            return LoginResponse.error("Demasiados intentos. Intente más tarde.");
        }

        if (loginAttemptService.isAccountLocked(username)) {
            long minutesRemaining = loginAttemptService.getAttemptInfo(username)
                .map(a -> a.getMinutesUntilUnlock()).orElse(0L);
            log.warn("Usuario bloqueado por intentos fallidos: {}", username);
            securityAuditService.logSecurityEvent(
                SecurityAuditService.SecurityEvent.LOGIN_BLOCKED,
                username, ipAddress, userAgent,
                Map.of("reason", "ACCOUNT_LOCKED", "minutes_remaining", minutesRemaining));
            return LoginResponse.error(String.format("Cuenta bloqueada. Intente en %d minutos.", minutesRemaining));
        }

        User user = userRepository.findByUsername(username)
            .orElseGet(() -> userRepository.findByEmail(username).orElse(null));

        if (user == null) {
            loginAttemptService.recordFailedAttempt(username, ipAddress, userAgent);
            securityAuditService.logSecurityEvent(
                SecurityAuditService.SecurityEvent.LOGIN_FAILED,
                username, ipAddress, userAgent, Map.of("reason", "USER_NOT_FOUND"));
            log.warn("Usuario no encontrado: {}", username);
            return LoginResponse.error("Credenciales inválidas");
        }

        if (user.getStatus() != User.UserStatus.ACTIVE) {
            loginAttemptService.recordFailedAttempt(username, ipAddress, userAgent);
            securityAuditService.logSecurityEvent(
                SecurityAuditService.SecurityEvent.LOGIN_BLOCKED,
                user.getId(), ipAddress, userAgent,
                Map.of("reason", "Cuenta inactiva o bloqueada", "status", user.getStatus()));
            return LoginResponse.error("Credenciales inválidas");
        }

        if (!passwordEncoder.matches(password, user.getPassword())) {
            loginAttemptService.recordFailedAttempt(username, ipAddress, userAgent);
            securityAuditService.logSecurityEvent(
                SecurityAuditService.SecurityEvent.LOGIN_FAILED,
                user.getId(), ipAddress, userAgent, Map.of("reason", "Contraseña incorrecta"));
            return LoginResponse.error("Credenciales inválidas");
        }

        if (defaultAccountPolicy.mustChangePassword(user)) {
            securityAuditService.logSecurityEvent(
                SecurityAuditService.SecurityEvent.LOGIN_BLOCKED,
                user.getId(), ipAddress, userAgent, Map.of("reason", "PASSWORD_CHANGE_REQUIRED"));
            return LoginResponse.error("Debe cambiar la contraseña desde el panel antes de usar la API");
        }

        String[] userRoles = roleNames(user);
        if (mfaService.mustSetUpMfa(user.getId(), userRoles)) {
            securityAuditService.logSecurityEvent(
                SecurityAuditService.SecurityEvent.LOGIN_BLOCKED,
                user.getId(), ipAddress, userAgent, Map.of("reason", "MFA_SETUP_REQUIRED"));
            return LoginResponse.error("Debe configurar MFA desde el panel antes de usar la API");
        }

        MfaService.MfaRequirementStatus mfaRequirement = mfaService.isMfaRequired(user.getId(), userRoles);

        if (mfaRequirement.isRequired()) {
            log.info("MFA requerido para usuario: {} desde IP: {}", username, ipAddress);
            return LoginResponse.mfaRequired(user.getId().toString(), username, user.getEmail(),
                user.getFirstName(), user.getLastName(), mfaChallengeService.issue(user.getId()));
        }

        return completeAuthentication(user, ipAddress, userAgent);
    }

    private static String[] roleNames(User user) {
        return user.getAuthorities().stream()
            .map(auth -> auth.getAuthority().replace("ROLE_", ""))
            .toArray(String[]::new);
    }

    /**
     * Segundo paso del login. El usuario sale del reto que entregó {@link #authenticate} tras validar la contraseña,
     * nunca de la petición: el código MFA por sí solo no da acceso.
     */
    public LoginResponse authenticateMfa(String mfaToken, String mfaCode, String deviceFingerprint,
                                          String ipAddress, String userAgent) {
        User user = mfaChallengeService.findUser(mfaToken)
            .flatMap(userRepository::findById)
            .filter(candidate -> candidate.getStatus() == User.UserStatus.ACTIVE)
            .orElse(null);
        if (user == null) {
            return LoginResponse.error("La verificación venció. Inicie sesión de nuevo.");
        }

        boolean mfaValid = mfaService.verifyMfaCode(user.getId(), mfaCode, deviceFingerprint, ipAddress, userAgent);

        if (!mfaValid) {
            securityAuditService.logSecurityEvent(
                SecurityAuditService.SecurityEvent.SUSPICIOUS_ACTIVITY,
                user.getId(), ipAddress, userAgent, Map.of("action", "MFA_FAILED"));
            return LoginResponse.error("Código MFA inválido");
        }
        if (!mfaChallengeService.consume(mfaToken)) {
            return LoginResponse.error("La verificación venció. Inicie sesión de nuevo.");
        }

        return completeAuthentication(user, ipAddress, userAgent);
    }

    private LoginResponse completeAuthentication(User user, String ipAddress, String userAgent) {
        loginAttemptService.recordSuccessfulLogin(user.getUsername(), ipAddress, userAgent);

        user.setLastLoginAt(LocalDateTime.now());
        userRepository.save(user);

        String sessionId = UUID.randomUUID().toString();
        String accessToken = jwtService.generateAccessToken(user, sessionId);
        String refreshToken = jwtService.generateRefreshToken(user, sessionId);

        sessionManagementService.createSession(user.getId(), user.getUsername(), accessToken, ipAddress, userAgent);

        securityAuditService.logSecurityEvent(
            SecurityAuditService.SecurityEvent.LOGIN_SUCCESS,
            user.getId(), ipAddress, userAgent,
            Map.of("roles", user.getRoles().stream().map(r -> r.getName()).toList(),
                   "mfa_used", mfaService.isMfaEnabled(user.getId())));

        log.info("Usuario autenticado: {} desde IP: {}", user.getUsername(), ipAddress);
        return LoginResponse.success(accessToken, refreshToken, user);
    }

    public LogoutResponse logout(String authHeader, String ipAddress, String userAgent) {
        try {
            if (authHeader != null && authHeader.startsWith("Bearer ")) {
                String token = authHeader.substring(7).trim();

                if (!token.isEmpty()) {
                    String username = "unknown";
                    UUID userId = null;
                    try {
                        username = jwtService.extractUsername(token);
                        User user = userRepository.findByUsername(username).orElse(null);
                        if (user != null) userId = user.getId();
                    } catch (Exception ignored) {}

                    if (!userRateLimitService.isAllowed(username, "LOGOUT", ipAddress, userAgent)) {
                        return LogoutResponse.error("Demasiados intentos de logout");
                    }

                    sessionManagementService.getSessionInfo(token).ifPresent(session -> {
                        if (session.isActive()) {
                            sessionManagementService.terminateSession(session.getId(), "USER_LOGOUT", "USER");
                        }
                    });

                    long remainingTimeMs = jwtService.getRemainingExpirationTime(token);
                    if (remainingTimeMs > 0) {
                        tokenBlacklistService.blacklistJti(jwtService.extractJti(token), remainingTimeMs);
                        jwtService.revokeSession(token);   // también el token de renovación
                    }

                    securityAuditService.logSecurityEvent(
                        SecurityAuditService.SecurityEvent.LOGOUT,
                        userId, ipAddress, userAgent,
                        Map.of("token_blacklisted", remainingTimeMs > 0));
                }
            }

            return LogoutResponse.success();
        } catch (Exception e) {
            log.error("Error durante logout desde IP {}: {}", ipAddress, e.getMessage(), e);
            return LogoutResponse.success();
        }
    }

    public TokenRefreshResponse refreshToken(String refreshToken) {
        try {
            if (!jwtService.isRefreshTokenValid(refreshToken)) {
                return TokenRefreshResponse.error("Refresh token inválido");
            }

            UUID userId = UUID.fromString(jwtService.extractSubject(refreshToken));
            UUID instanceId = UUID.fromString(jwtService.extractInstanceId(refreshToken));
            User user = userRepository.findByIdAndInstanceId(userId, instanceId)
                .filter(candidate -> candidate.getStatus() == User.UserStatus.ACTIVE)
                .filter(candidate -> jwtService.matchesCredential(refreshToken, candidate))
                .orElseThrow(() -> new UsernameNotFoundException("Usuario no encontrado, inactivo o con otra contraseña"));

            if (mfaService.mustSetUpMfa(user.getId(), roleNames(user))) {
                return TokenRefreshResponse.error("Debe configurar MFA desde el panel antes de usar la API");
            }

            // Un solo uso: el token presentado deja de valer al entregar el nuevo
            if (!tokenBlacklistService.revokeOnce(jwtService.extractJti(refreshToken),
                    jwtService.getRemainingExpirationTime(refreshToken))) {
                return TokenRefreshResponse.error("Refresh token inválido");
            }

            String sessionId = jwtService.extractSessionId(refreshToken);
            return TokenRefreshResponse.success(
                jwtService.generateAccessToken(user, sessionId),
                jwtService.generateRefreshToken(user, sessionId));
        } catch (Exception e) {
            log.error("Error refrescando token: {}", e.getMessage());
            return TokenRefreshResponse.error("Error refrescando token");
        }
    }

    public boolean validateToken(String token) {
        return jwtService.isTokenValid(token);
    }

    public User getUserFromToken(String token) {
        String username = jwtService.extractUsername(token);
        return userRepository.findByUsername(username).orElse(null);
    }

    // Response DTOs

    public static class LoginResponse {
        private final String status;
        private final String message;
        private final String accessToken;
        private final String refreshToken;
        private final UserInfo userInfo;
        private final String mfaToken;

        private LoginResponse(String status, String message, String accessToken, String refreshToken, UserInfo userInfo,
                              String mfaToken) {
            this.status = status;
            this.message = message;
            this.accessToken = accessToken;
            this.refreshToken = refreshToken;
            this.userInfo = userInfo;
            this.mfaToken = mfaToken;
        }

        public static LoginResponse error(String message) {
            return new LoginResponse("ERROR", message, null, null, null, null);
        }

        public static LoginResponse mfaRequired(String id, String username, String email, String firstName, String lastName,
                                                String mfaToken) {
            return new LoginResponse("MFA_REQUIRED", "Se requiere autenticación de dos factores", null, null,
                new UserInfo(id, username, email, firstName, lastName, "MFA_PENDING"), mfaToken);
        }

        public static LoginResponse success(String accessToken, String refreshToken, User user) {
            UserInfo info = new UserInfo(
                user.getId().toString(), user.getUsername(), user.getEmail(),
                user.getFirstName(), user.getLastName(),
                user.getRoles().isEmpty() ? "USER" : user.getRoles().get(0).getName());
            return new LoginResponse("SUCCESS", "Login exitoso", accessToken, refreshToken, info, null);
        }

        public String getStatus() { return status; }
        public String getMessage() { return message; }
        public String getAccessToken() { return accessToken; }
        public String getRefreshToken() { return refreshToken; }
        public UserInfo getUserInfo() { return userInfo; }
        /** Solo con {@code MFA_REQUIRED}: se envía a {@code /mfa/authenticate} junto con el código. */
        public String getMfaToken() { return mfaToken; }
    }

    public record UserInfo(String id, String username, String email, String firstName, String lastName, String role) {}

    public static class LogoutResponse {
        private final String status;
        private final String message;

        private LogoutResponse(String status, String message) {
            this.status = status;
            this.message = message;
        }

        public static LogoutResponse success() { return new LogoutResponse("SUCCESS", "Logout completado"); }
        public static LogoutResponse error(String message) { return new LogoutResponse("ERROR", message); }

        public String getStatus() { return status; }
        public String getMessage() { return message; }
    }

    public static class TokenRefreshResponse {
        private final String status;
        private final String message;
        private final String accessToken;
        private final String refreshToken;

        private TokenRefreshResponse(String status, String message, String accessToken, String refreshToken) {
            this.status = status;
            this.message = message;
            this.accessToken = accessToken;
            this.refreshToken = refreshToken;
        }

        public static TokenRefreshResponse success(String accessToken, String refreshToken) {
            return new TokenRefreshResponse("SUCCESS", "Token refrescado", accessToken, refreshToken);
        }
        public static TokenRefreshResponse error(String message) {
            return new TokenRefreshResponse("ERROR", message, null, null);
        }

        public String getStatus() { return status; }
        public String getMessage() { return message; }
        public String getAccessToken() { return accessToken; }
        public String getRefreshToken() { return refreshToken; }
    }
}
