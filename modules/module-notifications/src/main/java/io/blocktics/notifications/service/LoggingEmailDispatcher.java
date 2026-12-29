package io.blocktics.notifications.service;

import io.blocktics.notifications.domain.Notification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Implementación segura por defecto cuando no hay proveedor SMTP configurado.
 * No registra PII completa en logs de producción.
 */
@Component
public class LoggingEmailDispatcher implements NotificationEmailDispatcher {

    private static final Logger log = LoggerFactory.getLogger(LoggingEmailDispatcher.class);

    @Override
    public void sendEmail(Notification notification) {
        log.info("Notificación EMAIL registrada (sin proveedor SMTP activo) — id={}, instanceId={}, category={}",
                notification.getId(), notification.getInstanceId(), notification.getCategory());
    }
}
