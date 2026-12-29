package io.blocktics.permissions.registry;

import io.blocktics.platform.security.PermissionContribution;
import io.blocktics.platform.security.PermissionDefinition;
import org.springframework.stereotype.Component;

import java.util.List;

/** Permisos de plataforma: usuarios, instancias y sistema (ADR-0057). Solo se dan desde roles globales. */
@Component
public class PlatformPermissions implements PermissionContribution {

    @Override
    public List<PermissionDefinition> permissions() {
        return List.of(
            PermissionDefinition.instance("user:read", "Usuarios", "Ver usuarios", null),
            PermissionDefinition.instance("user:create", "Usuarios", "Crear usuarios", null),
            PermissionDefinition.instance("user:update", "Usuarios", "Editar usuarios y sus roles", null),
            PermissionDefinition.instance("user:delete", "Usuarios", "Eliminar usuarios", null),
            PermissionDefinition.instance("instance:read", "Instancias", "Ver instancias", null),
            PermissionDefinition.instance("instance:create", "Instancias", "Crear instancias", null),
            PermissionDefinition.instance("instance:update", "Instancias", "Editar instancias", null),
            PermissionDefinition.instance("instance:delete", "Instancias", "Eliminar instancias", null),
            PermissionDefinition.instance("system:admin", "Sistema", "Administración total del sistema", null)
        );
    }
}
