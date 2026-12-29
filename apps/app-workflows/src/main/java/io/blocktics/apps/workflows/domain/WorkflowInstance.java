package io.blocktics.apps.workflows.domain;

import io.blocktics.platform.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "wf_instances")
public class WorkflowInstance extends BaseEntity {

    @Column(name = "instance_id", nullable = false)
    private UUID instanceId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "workflow_id", nullable = false)
    private WorkflowDefinition workflow;

    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "session_id")
    private String sessionId;

    @Column(name = "current_step_key", nullable = false)
    private String currentStepKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private InstanceStatus status = InstanceStatus.IN_PROGRESS;

    @Column(name = "context_data", columnDefinition = "TEXT", nullable = false)
    private String contextData = "{}";

    @Column(name = "submitter_ip")
    private String submitterIp;

    public WorkflowInstance() {
    }

    public WorkflowInstance(UUID instanceId, WorkflowDefinition workflow, UUID userId,
                            String sessionId, String currentStepKey, String submitterIp) {
        this.instanceId = instanceId;
        this.workflow = workflow;
        this.userId = userId;
        this.sessionId = sessionId;
        this.currentStepKey = currentStepKey;
        this.submitterIp = submitterIp;
        this.status = InstanceStatus.IN_PROGRESS;
        this.contextData = "{}";
    }

    public UUID getInstanceId() {
        return instanceId;
    }

    public void setInstanceId(UUID instanceId) {
        this.instanceId = instanceId;
    }

    public WorkflowDefinition getWorkflow() {
        return workflow;
    }

    public void setWorkflow(WorkflowDefinition workflow) {
        this.workflow = workflow;
    }

    public UUID getUserId() {
        return userId;
    }

    public void setUserId(UUID userId) {
        this.userId = userId;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public String getCurrentStepKey() {
        return currentStepKey;
    }

    public void setCurrentStepKey(String currentStepKey) {
        this.currentStepKey = currentStepKey;
    }

    public InstanceStatus getStatus() {
        return status;
    }

    public void setStatus(InstanceStatus status) {
        this.status = status;
    }

    public String getContextData() {
        return contextData;
    }

    public void setContextData(String contextData) {
        this.contextData = contextData;
    }

    public String getSubmitterIp() {
        return submitterIp;
    }

    public void setSubmitterIp(String submitterIp) {
        this.submitterIp = submitterIp;
    }
}
