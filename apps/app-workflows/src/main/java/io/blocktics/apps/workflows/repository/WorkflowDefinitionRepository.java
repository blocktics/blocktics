package io.blocktics.apps.workflows.repository;

import io.blocktics.apps.workflows.domain.WorkflowDefinition;
import io.blocktics.apps.workflows.domain.WorkflowStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface WorkflowDefinitionRepository extends JpaRepository<WorkflowDefinition, UUID> {

    Optional<WorkflowDefinition> findByIdAndInstanceId(UUID id, UUID instanceId);

    Optional<WorkflowDefinition> findBySlugAndInstanceId(String slug, UUID instanceId);

    List<WorkflowDefinition> findByInstanceIdOrderByCreatedAtDesc(UUID instanceId);

    List<WorkflowDefinition> findByInstanceIdAndSiteIdOrderByCreatedAtDesc(UUID instanceId, UUID siteId);

    List<WorkflowDefinition> findByInstanceIdAndStatus(UUID instanceId, WorkflowStatus status);

    boolean existsByInstanceIdAndSlug(UUID instanceId, String slug);

    boolean existsByInstanceIdAndSlugAndIdNot(UUID instanceId, String slug, UUID id);
}
