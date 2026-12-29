package io.blocktics.apps.workflows.repository;

import io.blocktics.apps.workflows.domain.WorkflowStep;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface WorkflowStepRepository extends JpaRepository<WorkflowStep, UUID> {

    List<WorkflowStep> findByWorkflowIdOrderByOrderIndexAsc(UUID workflowId);

    Optional<WorkflowStep> findByWorkflowIdAndStepKey(UUID workflowId, String stepKey);

    void deleteByWorkflowId(UUID workflowId);
}
