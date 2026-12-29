package io.blocktics.apps.workflows.repository;

import io.blocktics.apps.workflows.domain.InstanceStatus;
import io.blocktics.apps.workflows.domain.WorkflowInstance;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface WorkflowInstanceRepository extends JpaRepository<WorkflowInstance, UUID> {

    Optional<WorkflowInstance> findByIdAndInstanceId(UUID id, UUID instanceId);

    List<WorkflowInstance> findByWorkflowIdAndInstanceIdOrderByCreatedAtDesc(UUID workflowId, UUID instanceId);

    List<WorkflowInstance> findByInstanceIdOrderByCreatedAtDesc(UUID instanceId);

    List<WorkflowInstance> findByInstanceIdAndStatus(UUID instanceId, InstanceStatus status);

    long countByWorkflowIdAndInstanceId(UUID workflowId, UUID instanceId);
}
