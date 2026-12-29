package io.blocktics.apps.workflows.event;

import io.blocktics.platform.event.DomainEvent;

import java.util.UUID;

public class WorkflowStartedEvent extends DomainEvent {

    private final UUID workflowInstanceId;
    private final UUID workflowId;
    private final String workflowSlug;

    public WorkflowStartedEvent(UUID tenantId, UUID workflowInstanceId, UUID workflowId, String workflowSlug) {
        super(tenantId);
        this.workflowInstanceId = workflowInstanceId;
        this.workflowId = workflowId;
        this.workflowSlug = workflowSlug;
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
}
