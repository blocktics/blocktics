package io.blocktics.objects.security;

import io.blocktics.platform.security.PermissionContribution;
import io.blocktics.platform.security.PermissionDefinition;
import io.blocktics.platform.security.PermissionNames;
import org.springframework.stereotype.Component;

import java.util.List;

/** Permisos fijos de objetos dinámicos y tableros (ADR-0057). Los de cada objeto y tablero son dinámicos. */
@Component
public class ObjectPermissions implements PermissionContribution {

    @Override
    public List<PermissionDefinition> permissions() {
        return List.of(
            PermissionDefinition.instance(PermissionNames.OBJECTS_DEFINITIONS_MANAGE, "Objetos dinámicos",
                "Crear y configurar objetos", "Campos, relaciones, publicación y vista de gestión."),
            PermissionDefinition.instance(PermissionNames.DASHBOARDS_MANAGE, "Tableros",
                "Crear y configurar tableros", null)
        );
    }
}
