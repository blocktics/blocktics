package io.blocktics.auth.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Map;

@Service
public class SecurityAlertService {

    private static final Logger log = LoggerFactory.getLogger(SecurityAlertService.class);

    private final SecurityAuditService securityAuditService;
    private final LoginAttemptService loginAttemptService;

    @Value("${security.alerts.multiple-failures-threshold:3}")
    private int multipleFailuresThreshold;

    @Value("${security.alerts.brute-force-alert-threshold:5}")
    private int bruteForceAlertThreshold;

    @Value("${security.alerts.suspicious-activity-threshold:10}")
    private int suspiciousActivityThreshold;

    public SecurityAlertService(SecurityAuditService securityAuditService,
                                 LoginAttemptService loginAttemptService) {
        this.securityAuditService = securityAuditService;
        this.loginAttemptService = loginAttemptService;
    }

    public void evaluateAlert(SecurityAuditService.SecurityEvent event, String username,
                              String ipAddress, String userAgent, Map<String, Object> metadata) {
        switch (event) {
            case LOGIN_FAILED -> checkMultipleFailuresAlert(username, ipAddress, userAgent, metadata);
            case LOGIN_BLOCKED -> sendAccountBlockedAlert(username, ipAddress, metadata);
            case SUSPICIOUS_ACTIVITY -> evaluateSuspiciousActivityAlert(username, ipAddress, userAgent, metadata);
            case ACCOUNT_LOCKED -> sendCriticalSecurityAlert("Cuenta bloqueada", username, ipAddress,
                "La cuenta ha sido bloqueada por múltiples intentos fallidos", metadata);
            default -> { /* No action needed */ }
        }
    }

    private void checkMultipleFailuresAlert(String username, String ipAddress,
                                            String userAgent, Map<String, Object> metadata) {
        loginAttemptService.getAttemptInfo(username).ifPresent(attempt -> {
            if (attempt.getAttempts() >= multipleFailuresThreshold) {
                sendSecurityAlert("Múltiples intentos fallidos",
                    String.format("Usuario %s ha tenido %d intentos fallidos desde IP %s", username, attempt.getAttempts(), ipAddress),
                    SecurityAlertLevel.MEDIUM,
                    Map.of("username", username, "ip_address", ipAddress, "failed_attempts", attempt.getAttempts()));
            }
            if (attempt.isBruteForceAttack(bruteForceAlertThreshold, 30)) {
                sendCriticalSecurityAlert("Posible ataque de fuerza bruta",
                    String.format("Detectado patrón de ataque en usuario %s desde IP %s", username, ipAddress),
                    Map.of("username", username, "ip_address", ipAddress, "total_failed_attempts", attempt.getTotalFailedAttempts()));
            }
        });
    }

    private void evaluateSuspiciousActivityAlert(String username, String ipAddress,
                                                 String userAgent, Map<String, Object> metadata) {
        String activityType = (String) metadata.getOrDefault("attack_type", "UNKNOWN");

        switch (activityType) {
            case "BRUTE_FORCE" -> sendCriticalSecurityAlert("Ataque de fuerza bruta detectado",
                String.format("Ataque de fuerza bruta desde IP %s afectando usuario %s", ipAddress, username),
                Map.of("username", username, "ip_address", ipAddress, "attack_type", activityType));
            case "RATE_LIMIT_EXCEEDED" -> sendSecurityAlert("Límite de tasa excedido",
                String.format("Usuario %s excedió límite de tasa desde IP %s", username, ipAddress),
                SecurityAlertLevel.MEDIUM,
                Map.of("username", username, "ip_address", ipAddress, "limit_exceeded", true));
            default -> {
                if ("HIGH".equals(metadata.get("risk_level"))) {
                    sendSecurityAlert("Actividad sospechosa de alto riesgo",
                        String.format("Actividad de alto riesgo detectada para usuario %s", username),
                        SecurityAlertLevel.HIGH, metadata);
                }
            }
        }
    }

    private void sendAccountBlockedAlert(String username, String ipAddress, Map<String, Object> metadata) {
        sendSecurityAlert("Cuenta bloqueada",
            String.format("La cuenta %s ha sido bloqueada desde IP %s", username, ipAddress),
            SecurityAlertLevel.HIGH,
            Map.of("username", username, "ip_address", ipAddress, "account_blocked", true));
    }

    private void sendSecurityAlert(String title, String message, SecurityAlertLevel level, Map<String, Object> context) {
        log.warn("ALERTA DE SEGURIDAD [{}] - {}: {}", level, title, message);
        securityAuditService.logSecurityEvent(
            SecurityAuditService.SecurityEvent.SUSPICIOUS_ACTIVITY,
            "system", "system", "security_alert",
            Map.of("alert_title", title, "alert_message", message, "alert_level", level.toString(), "alert_context", context));
    }

    private void sendCriticalSecurityAlert(String title, String username, String ipAddress,
                                           String message, Map<String, Object> context) {
        sendSecurityAlert(title, message, SecurityAlertLevel.CRITICAL, context);
        log.error("ACCION INMEDIATA REQUERIDA: {}", title);
    }

    private void sendCriticalSecurityAlert(String title, String message, Map<String, Object> context) {
        sendSecurityAlert(title, message, SecurityAlertLevel.CRITICAL, context);
        log.error("ACCION INMEDIATA REQUERIDA: {}", title);
    }

    @Scheduled(cron = "0 0 6 * * ?")
    public void generateDailySecurityReport() {
        var stats = loginAttemptService.getSecurityStats();
        log.info("REPORTE DIARIO - Cuentas bloqueadas: {}, Intentos fallidos 24h: {}, Alto riesgo: {}",
            stats.getLockedAccounts(), stats.getFailedAttempts24h(), stats.getHighRiskAccounts());
    }

    @Scheduled(fixedRate = 1800000)
    public void checkActiveThreats() {
        var stats = loginAttemptService.getSecurityStats();
        if (stats.getLockedAccounts() > suspiciousActivityThreshold) {
            sendCriticalSecurityAlert("Múltiples cuentas bloqueadas",
                String.format("Detectadas %d cuentas bloqueadas. Posible ataque coordinado.", stats.getLockedAccounts()),
                Map.of("threat_type", "COORDINATED_ATTACK", "locked_accounts", stats.getLockedAccounts()));
        }
    }

    public enum SecurityAlertLevel {
        LOW("Bajo"), MEDIUM("Medio"), HIGH("Alto"), CRITICAL("Crítico");

        private final String description;
        SecurityAlertLevel(String description) { this.description = description; }
        public String getDescription() { return description; }
    }
}
