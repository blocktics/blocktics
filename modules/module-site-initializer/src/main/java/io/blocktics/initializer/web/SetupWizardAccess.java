package io.blocktics.initializer.web;

import io.blocktics.auth.service.SecurityAuditService;
import io.blocktics.initializer.service.SetupService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;

/**
 * Decide quién puede usar el asistente {@code /setup} (RULE-SETUP-001).
 *
 * <p>Crea un SUPER_ADMIN sin iniciar sesión, así que exige dos condiciones: que la instalación nunca haya tenido un
 * administrador utilizable y que quien la configura conozca {@code blocktics.setup.token}. Sin token definido
 * permanece cerrado.</p>
 */
@Component
public class SetupWizardAccess {

    /** Resultado de presentar el código de instalación. */
    public enum Unlock { ACCEPTED, WRONG_CODE, TOO_MANY_ATTEMPTS }

    private record Failure(String ip, Instant at) {}

    static final int MIN_TOKEN_LENGTH = 16;
    static final Duration WINDOW = Duration.ofMinutes(15);
    static final int MAX_FAILURES_PER_IP = 5;
    /** Tope entre todas las IP, que se pueden falsificar. */
    static final int MAX_FAILURES = 30;

    private static final Logger log = LoggerFactory.getLogger(SetupWizardAccess.class);

    private final SetupService setupService;
    private final SecurityAuditService auditService;
    private final String token;
    private final Clock clock;
    private final Deque<Failure> failures = new ArrayDeque<>();

    @Autowired
    public SetupWizardAccess(SetupService setupService, SecurityAuditService auditService,
                             @Value("${blocktics.setup.token:}") String token) {
        this(setupService, auditService, token, Clock.systemUTC());
    }

    SetupWizardAccess(SetupService setupService, SecurityAuditService auditService, String token, Clock clock) {
        this.setupService = setupService;
        this.auditService = auditService;
        this.clock = clock;
        this.token = token == null ? "" : token.trim();
    }

    public boolean isAvailable() {
        return hasValidToken() && setupService.isPristine();
    }

    /** Comprueba el código con límite de fallos por IP y global. El recuento vive en memoria: solo hay una réplica. */
    public synchronized Unlock unlock(String candidate, String ip, String userAgent) {
        Instant now = clock.instant();
        failures.removeIf(failure -> !failure.at().isAfter(now.minus(WINDOW)));
        if (failures.size() >= MAX_FAILURES
                || failures.stream().filter(failure -> failure.ip().equals(ip)).count() >= MAX_FAILURES_PER_IP) {
            audit(SecurityAuditService.SecurityEvent.SUSPICIOUS_ACTIVITY, ip, userAgent, "SETUP_UNLOCK_BLOCKED");
            return Unlock.TOO_MANY_ATTEMPTS;
        }
        if (!matches(candidate)) {
            failures.add(new Failure(ip, now));
            audit(SecurityAuditService.SecurityEvent.SUSPICIOUS_ACTIVITY, ip, userAgent, "SETUP_UNLOCK_FAILED");
            return Unlock.WRONG_CODE;
        }
        audit(SecurityAuditService.SecurityEvent.SETUP_UNLOCKED, ip, userAgent, "SETUP_UNLOCKED");
        return Unlock.ACCEPTED;
    }

    private void audit(SecurityAuditService.SecurityEvent event, String ip, String userAgent, String action) {
        auditService.logSecurityEvent(event, (String) null, ip, userAgent, Map.of("action", action));
    }

    private boolean matches(String candidate) {
        return hasValidToken() && candidate != null && MessageDigest.isEqual(
            token.getBytes(StandardCharsets.UTF_8), candidate.trim().getBytes(StandardCharsets.UTF_8));
    }

    private boolean hasValidToken() {
        return token.length() >= MIN_TOKEN_LENGTH;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void explainPendingSetup() {
        if (!setupService.isPristine()) {
            return;
        }
        if (hasValidToken()) {
            log.warn("Instalación sin administrador: complete la configuración en /setup con su código de instalación");
        } else {
            log.warn("Instalación sin administrador y asistente cerrado: defina BLOCKTICS_SETUP_TOKEN "
                + "(mínimo {} caracteres) y reinicie para usar /setup", MIN_TOKEN_LENGTH);
        }
    }
}
