package io.blocktics.apps.workflows.event;

import io.blocktics.apps.workflows.domain.InstanceStatus;
import io.blocktics.platform.event.DomainEvent;

import java.util.UUID;

public class WorkflowCompletedEvent extends DomainEvent {

    private final UUID workflowInstanceId;
    private final UUID workflowId;
    private final String workflowSlug;
    private final InstanceStatus finalStatus;

    public WorkflowCompletedEvent(UUID tenantId, UUID workflowInstanceId, UUID workflowId, String workflowSlug, InstanceStatus finalStatus) {
        super(tenantId);
        this.workflowInstanceId = workflowInstanceId;
        this.workflowId = workflowId;
        this.workflowSlug = workflowSlug;
        this.finalStatus = finalStatus;
    }

    public UUID workflowInstanceId() {
        return workflowInstanceId;
    }

    public UUID workflowId() {
        return workflowId;
    }

    public String workflowSlug() {
        return workflowSlug;
    }

    public InstanceStatus finalStatus() {
        return finalStatus;
    }
}
