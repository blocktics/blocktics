package io.blocktics.apps.workflows.security;

import io.blocktics.apps.workflows.domain.WorkflowDefinition;
import io.blocktics.apps.workflows.domain.WorkflowStatus;
import io.blocktics.apps.workflows.repository.WorkflowDefinitionRepository;
import io.blocktics.platform.security.DynamicPermissionSource;
import io.blocktics.platform.security.PermissionDefinition;
import io.blocktics.platform.security.PermissionNames;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Un permiso {@code workflows:{slug}:run} por flujo publicado (ADR-0057 §4). Lo usan los flujos con
 * {@code accessPolicy = "PERMISSION"} (su propio permiso) y se puede dar desde un rol de sitio.
 */
@Component
public class WorkflowPermissionSource implements DynamicPermissionSource {

    private final WorkflowDefinitionRepository repository;

    public WorkflowPermissionSource(WorkflowDefinitionRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional(readOnly = true)
    public List<PermissionDefinition> permissionsFor(UUID instanceId) {
        return repository.findByInstanceIdAndStatus(instanceId, WorkflowStatus.PUBLISHED).stream()
            .filter(def -> PermissionNames.isValidSegment(def.getSlug()))
            .map(WorkflowPermissionSource::definition)
            .toList();
    }

    private static PermissionDefinition definition(WorkflowDefinition def) {
        String name = def.getName() != null && !def.getName().isBlank() ? def.getName().trim() : def.getSlug();
        return PermissionDefinition.site(PermissionNames.workflowRun(def.getSlug()), "Flujos de trabajo",
            "Ejecutar «" + name + "»", null);
    }
}
