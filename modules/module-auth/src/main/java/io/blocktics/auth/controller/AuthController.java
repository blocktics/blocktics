package io.blocktics.auth.controller;

import io.blocktics.auth.domain.User;
import io.blocktics.auth.service.AuthService;
import io.blocktics.auth.service.LoginAttemptService;
import io.blocktics.auth.service.MfaService;
import io.blocktics.auth.service.SessionManagementService;
import io.blocktics.auth.service.UserRateLimitService;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final AuthService authService;
    private final SessionManagementService sessionManagementService;
    private final LoginAttemptService loginAttemptService;
    private final UserRateLimitService userRateLimitService;
    private final MfaService mfaService;

    public AuthController(AuthService authService,
                          SessionManagementService sessionManagementService,
                          LoginAttemptService loginAttemptService,
                          UserRateLimitService userRateLimitService,
                          MfaService mfaService) {
        this.authService = authService;
        this.sessionManagementService = sessionManagementService;
        this.loginAttemptService = loginAttemptService;
        this.userRateLimitService = userRateLimitService;
        this.mfaService = mfaService;
    }

    @PostMapping("/login")
    public ResponseEntity<AuthService.LoginResponse> login(
            @RequestBody LoginRequest request,
            HttpServletRequest httpRequest) {

        String ipAddress = resolveClientIp(httpRequest);
        String userAgent = httpRequest.getHeader("User-Agent");

        AuthService.LoginResponse response = authService.authenticate(
            request.username(), request.password(), ipAddress, userAgent);

        if ("ERROR".equals(response.getStatus())) {
            return ResponseEntity.badRequest().body(response);
        }
        return ResponseEntity.ok(response);
    }

    @PostMapping("/logout")
    public ResponseEntity<AuthService.LogoutResponse> logout(
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            HttpServletRequest httpRequest) {

        String ipAddress = resolveClientIp(httpRequest);
        String userAgent = httpRequest.getHeader("User-Agent");

        AuthService.LogoutResponse response = authService.logout(authHeader, ipAddress, userAgent);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthService.TokenRefreshResponse> refreshToken(
            @RequestBody TokenRefreshRequest request) {

        AuthService.TokenRefreshResponse response = authService.refreshToken(request.refreshToken());
        if ("ERROR".equals(response.getStatus())) {
            return ResponseEntity.badRequest().body(response);
        }
        return ResponseEntity.ok(response);
    }

    @PostMapping("/mfa/authenticate")
    public ResponseEntity<AuthService.LoginResponse> authenticateMfa(
            @RequestBody MfaLoginRequest request,
            HttpServletRequest httpRequest) {

        String ipAddress = resolveClientIp(httpRequest);
        String userAgent = httpRequest.getHeader("User-Agent");

        AuthService.LoginResponse response = authService.authenticateMfa(
            request.mfaToken(), request.mfaCode(), request.deviceFingerprint(),
            ipAddress, userAgent);

        if ("ERROR".equals(response.getStatus())) {
            return ResponseEntity.badRequest().body(response);
        }
        return ResponseEntity.ok(response);
    }

    @GetMapping("/health")
    public ResponseEntity<HealthResponse> health() {
        try {
            var sessionStats = sessionManagementService.getSessionStats();
            var securityStats = loginAttemptService.getSecurityStats();

            String message = String.format(
                "Auth running | Sessions: %d active | Lockouts: %d | Failed attempts (24h): %d",
                sessionStats.getActiveSessions(),
                securityStats.getLockedAccounts(),
                securityStats.getFailedAttempts24h());

            return ResponseEntity.ok(new HealthResponse("OK", message));
        } catch (Exception e) {
            return ResponseEntity.ok(new HealthResponse("DEGRADED", "Auth running with monitoring issues"));
        }
    }

    // ── Session management ───────────────────────────────────────────────────

    @GetMapping("/sessions")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<SessionInfo>> getActiveSessions(Authentication authentication) {
        try {
            UUID userId = currentUserId(authentication);
            List<SessionInfo> sessions = sessionManagementService.getActiveSessions(userId).stream()
                .map(s -> new SessionInfo(s.getId(), s.getDeviceFingerprint(), s.getIpAddress(),
                    s.getUserAgent(), s.getCreatedAt(), s.getLastActivityAt(), s.getExpiresAt(), s.isActive()))
                .toList();
            return ResponseEntity.ok(sessions);
        } catch (Exception e) {
            log.error("Error obteniendo sesiones: {}", e.getMessage());
            return ResponseEntity.badRequest().build();
        }
    }

    @DeleteMapping("/sessions/{sessionId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<GenericResponse> terminateSession(
            @PathVariable UUID sessionId,
            Authentication authentication) {

        try {
            boolean terminated = sessionManagementService.terminateOwnSession(
                currentUserId(authentication), sessionId, authentication.getName());
            if (terminated) {
                return ResponseEntity.ok(new GenericResponse("SUCCESS", "Sesión terminada exitosamente"));
            }
            return ResponseEntity.badRequest()
                .body(new GenericResponse("ERROR", "No se pudo terminar la sesión"));
        } catch (Exception e) {
            log.error("Error terminando sesión {}: {}", sessionId, e.getMessage());
            return ResponseEntity.badRequest()
                .body(new GenericResponse("ERROR", "Error interno del servidor"));
        }
    }

    @DeleteMapping("/sessions")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<GenericResponse> terminateAllSessions(Authentication authentication) {
        try {
            UUID userId = currentUserId(authentication);
            int terminated = sessionManagementService.terminateAllOwnSessions(userId, authentication.getName());
            return ResponseEntity.ok(new GenericResponse("SUCCESS",
                String.format("Terminadas %d sesiones exitosamente", terminated)));
        } catch (Exception e) {
            log.error("Error terminando todas las sesiones: {}", e.getMessage());
            return ResponseEntity.badRequest()
                .body(new GenericResponse("ERROR", "Error interno del servidor"));
        }
    }

    // ── Rate limiting ────────────────────────────────────────────────────────

    @GetMapping("/rate-limit")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<UserRateLimitService.RateLimitStatus> getRateLimitStatus(
            Authentication authentication) {

        try {
            var status = userRateLimitService.getRateLimitStatus(authentication.getName(), "LOGIN");
            return ResponseEntity.ok(status);
        } catch (Exception e) {
            log.error("Error obteniendo estado de rate limit: {}", e.getMessage());
            return ResponseEntity.badRequest().build();
        }
    }

    // ── Security stats (admin) ───────────────────────────────────────────────

    @GetMapping("/security/stats")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<SecurityStatsResponse> getSecurityStats() {
        try {
            var sessionStats = sessionManagementService.getSessionStats();
            var securityStats = loginAttemptService.getSecurityStats();
            var rateLimitStats = userRateLimitService.getGlobalStats();

            return ResponseEntity.ok(new SecurityStatsResponse(
                sessionStats.getTotalSessions(), sessionStats.getActiveSessions(),
                sessionStats.getExpiredSessions(), securityStats.getLockedAccounts(),
                securityStats.getFailedAttempts24h(), securityStats.getHighRiskAccounts(),
                rateLimitStats.currentlyBlocked(), rateLimitStats.activeLimits()));
        } catch (Exception e) {
            log.error("Error obteniendo estadísticas de seguridad: {}", e.getMessage());
            return ResponseEntity.badRequest().build();
        }
    }

    // ── MFA ─────────────────────────────────────────────────────────────────

    @PostMapping("/mfa/setup")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<MfaService.MfaSetupResponse> setupMfa(Authentication authentication) {
        try {
            UUID userId = currentUserId(authentication);
            return ResponseEntity.ok(mfaService.setupMfa(userId, authentication.getName()));
        } catch (Exception e) {
            log.error("Error configurando MFA: {}", e.getMessage());
            return ResponseEntity.badRequest().build();
        }
    }

    @PostMapping("/mfa/verify")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<GenericResponse> verifyMfa(
            @RequestBody MfaVerifyRequest request,
            Authentication authentication) {

        try {
            UUID userId = currentUserId(authentication);
            boolean success = mfaService.verifyAndEnableMfa(userId, request.verificationCode());
            if (success) {
                return ResponseEntity.ok(new GenericResponse("SUCCESS", "MFA habilitado exitosamente"));
            }
            return ResponseEntity.badRequest()
                .body(new GenericResponse("ERROR", "Código de verificación inválido"));
        } catch (Exception e) {
            log.error("Error verificando MFA: {}", e.getMessage());
            return ResponseEntity.badRequest()
                .body(new GenericResponse("ERROR", "Error interno del servidor"));
        }
    }

    @DeleteMapping("/mfa")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<GenericResponse> disableMfa(
            @RequestBody(required = false) MfaConfirmRequest confirmation,
            Authentication authentication,
            HttpServletRequest httpRequest) {

        try {
            UUID userId = currentUserId(authentication);
            if (!confirmWithCode(userId, confirmation, httpRequest)) {
                return ResponseEntity.badRequest()
                    .body(new GenericResponse("ERROR", "Código MFA inválido. MFA sigue activo."));
            }
            boolean success = mfaService.disableMfa(userId, "USER_REQUEST");
            if (success) {
                return ResponseEntity.ok(new GenericResponse("SUCCESS", "MFA deshabilitado exitosamente"));
            }
            return ResponseEntity.badRequest()
                .body(new GenericResponse("ERROR", "MFA no estaba habilitado"));
        } catch (Exception e) {
            log.error("Error deshabilitando MFA: {}", e.getMessage());
            return ResponseEntity.badRequest()
                .body(new GenericResponse("ERROR", "Error interno del servidor"));
        }
    }

    @PostMapping("/mfa/backup-codes")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<BackupCodesResponse> regenerateBackupCodes(
            @RequestBody(required = false) MfaConfirmRequest confirmation,
            Authentication authentication,
            HttpServletRequest httpRequest) {

        try {
            UUID userId = currentUserId(authentication);
            if (!confirmWithCode(userId, confirmation, httpRequest)) {
                return ResponseEntity.badRequest().build();
            }
            String[] codes = mfaService.regenerateBackupCodes(userId);
            return ResponseEntity.ok(new BackupCodesResponse(codes));
        } catch (Exception e) {
            log.error("Error regenerando códigos de respaldo: {}", e.getMessage());
            return ResponseEntity.badRequest().build();
        }
    }

    @GetMapping("/mfa/status")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<MfaService.MfaInfo> getMfaStatus(Authentication authentication) {
        try {
            UUID userId = currentUserId(authentication);
            return mfaService.getMfaInfo(userId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.ok(new MfaService.MfaInfo(false, null, null, 0, false, 0)));
        } catch (Exception e) {
            log.error("Error obteniendo status MFA: {}", e.getMessage());
            return ResponseEntity.badRequest().build();
        }
    }

    @GetMapping("/mfa/requirement")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<MfaService.MfaRequirementStatus> checkMfaRequirement(
            Authentication authentication) {

        try {
            UUID userId = currentUserId(authentication);
            String[] userRoles = authentication.getAuthorities().stream()
                .map(auth -> auth.getAuthority().replace("ROLE_", ""))
                .toArray(String[]::new);
            return ResponseEntity.ok(mfaService.isMfaRequired(userId, userRoles));
        } catch (Exception e) {
            log.error("Error verificando requerimiento MFA: {}", e.getMessage());
            return ResponseEntity.badRequest().build();
        }
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    /** El nombre de la autenticación es el username, no el id. */
    private static UUID currentUserId(Authentication authentication) {
        if (authentication.getPrincipal() instanceof User user) return user.getId();
        throw new IllegalStateException("La autenticación no corresponde a una cuenta");
    }

    /** Igual que en el panel: con un token robado no basta para quitar el segundo factor ni para obtener códigos. */
    private boolean confirmWithCode(UUID userId, MfaConfirmRequest confirmation, HttpServletRequest request) {
        String code = confirmation == null || confirmation.mfaCode() == null ? ""
            : confirmation.mfaCode().replaceAll("\\s", "");
        return !code.isEmpty() && mfaService.verifyMfaCode(
            userId, code, null, resolveClientIp(request), request.getHeader("User-Agent"));
    }

    private String resolveClientIp(HttpServletRequest request) {
        // Tomcat ya resolvió X-Forwarded-For con los proxies de confianza; leer la cabecera dejaría falsear la IP
        return request.getRemoteAddr();
    }

    // ── Request / Response records ───────────────────────────────────────────

    public record LoginRequest(String username, String password) {}

    public record TokenRefreshRequest(String refreshToken) {}

    public record MfaLoginRequest(String mfaToken, String mfaCode,
                                   String deviceFingerprint,
                                   String ipAddress, String userAgent) {}

    public record MfaVerifyRequest(String verificationCode) {}

    /** Código TOTP o de respaldo que confirma un cambio de MFA. */
    public record MfaConfirmRequest(String mfaCode) {}

    public record GenericResponse(String status, String message) {}

    public record HealthResponse(String status, String message) {}

    public record BackupCodesResponse(String[] backupCodes) {}

    public record SessionInfo(
            UUID sessionId, String deviceFingerprint, String ipAddress, String userAgent,
            java.time.LocalDateTime createdAt, java.time.LocalDateTime lastActivityAt,
            java.time.LocalDateTime expiresAt, boolean active) {}

    public record SecurityStatsResponse(
            long totalSessions, long activeSessions, long expiredSessions,
            long lockedAccounts, long failedAttempts24h, int highRiskAccounts,
            long currentlyBlockedByRateLimit, long activeRateLimits) {}
}
