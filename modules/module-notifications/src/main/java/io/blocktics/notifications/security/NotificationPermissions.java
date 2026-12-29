package io.blocktics.notifications.security;

import io.blocktics.platform.security.PermissionContribution;
import io.blocktics.platform.security.PermissionDefinition;
import org.springframework.stereotype.Component;

import java.util.List;

import static io.blocktics.platform.security.PermissionDefinition.instance;

@Component
public class NotificationPermissions implements PermissionContribution {

    private static final String GROUP = "Notificaciones";

    @Override
    public List<PermissionDefinition> permissions() {
        return List.of(
                instance("notifications:read", GROUP, "Consultar bandeja de notificaciones propias", null),
                instance("notifications:send", GROUP, "Enviar notificaciones a usuarios de la instancia", null),
                instance("notifications:manage", GROUP, "Administrar preferencias y canales de notificación", null)
        );
    }
}
