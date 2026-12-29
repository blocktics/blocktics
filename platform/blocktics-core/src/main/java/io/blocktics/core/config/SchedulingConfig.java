package io.blocktics.core.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Activa los métodos {@code @Scheduled} de la plataforma.
 *
 * Hasta que existió esta clase ningún {@code @Scheduled} se ejecutaba: faltaba
 * {@code @EnableScheduling}. Los trabajos que se activan con ella (todos en module-auth):
 * <ul>
 *   <li>{@code LoginAttemptService.cleanupExpiredLocks} (cada 5 min): quita los bloqueos de login vencidos.</li>
 *   <li>{@code LoginAttemptService.detectSuspiciousPatterns} (cada hora): audita las cuentas de alto riesgo con
 *       fallos en esa hora (no bloquea cuentas ni envía avisos).</li>
 *   <li>{@code SecurityAlertService.generateDailySecurityReport} (06:00, hora del servidor): solo log.</li>
 *   <li>{@code SecurityAlertService.checkActiveThreats} (cada 30 min): log y auditoría si hay muchas cuentas bloqueadas.</li>
 *   <li>{@code SessionManagementService.cleanupExpiredSessions} (cada 10 min): marca inactivas las sesiones vencidas.</li>
 * </ul>
 *
 * {@code SessionManagementService.cleanupInactiveSessions} no se programa hasta que se registre la actividad de
 * las sesiones (ver su Javadoc).
 *
 * Todos son idempotentes; con varias instancias corren en cada una (no hay bloqueo
 * distribuido), lo que solo duplica entradas de auditoría.
 *
 * Se puede apagar con {@code blocktics.scheduling.enabled=false}.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "blocktics.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
