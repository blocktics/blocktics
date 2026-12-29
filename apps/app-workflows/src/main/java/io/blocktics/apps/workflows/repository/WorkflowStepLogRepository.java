package io.blocktics.apps.workflows.repository;

import io.blocktics.apps.workflows.domain.WorkflowStepLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface WorkflowStepLogRepository extends JpaRepository<WorkflowStepLog, UUID> {

    List<WorkflowStepLog> findByWorkflowInstanceIdOrderByCreatedAtAsc(UUID workflowInstanceId);
}
