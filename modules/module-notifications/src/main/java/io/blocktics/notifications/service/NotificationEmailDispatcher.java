package io.blocktics.notifications.service;

import io.blocktics.notifications.domain.Notification;

/**
 * SPI opcional para entrega de notificaciones por correo electrónico.
 * Los workspaces pueden proveer un bean SMTP/SES/SendGrid; por defecto se usa {@link LoggingEmailDispatcher}.
 */
public interface NotificationEmailDispatcher {

    void sendEmail(Notification notification);
}
