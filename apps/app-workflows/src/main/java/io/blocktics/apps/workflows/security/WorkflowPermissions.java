package io.blocktics.apps.workflows.security;

import io.blocktics.platform.security.PermissionContribution;
import io.blocktics.platform.security.PermissionDefinition;
import org.springframework.stereotype.Component;

import java.util.List;

import static io.blocktics.platform.security.PermissionDefinition.instance;
import static io.blocktics.platform.security.PermissionDefinition.site;

/**
 * Permisos fijos de flujos de trabajo (ADR-0057). Los de cada flujo ({@code workflows:{slug}:run}) los da
 * {@link WorkflowPermissionSource}.
 */
@Component
public class WorkflowPermissions implements PermissionContribution {

    private static final String GROUP = "Flujos de trabajo";

    @Override
    public List<PermissionDefinition> permissions() {
        return List.of(
            instance("workflows:manage", GROUP, "Diseñar y publicar flujos", null),
            site("workflows:view", GROUP, "Ver flujos", null),
            site("workflows:submissions:read", GROUP, "Ver envíos de los flujos", null),
            site("workflows:approve", GROUP, "Aprobar pasos de los flujos", null)
        );
    }
}
