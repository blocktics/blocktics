package io.blocktics.apps.workflows.domain;

import io.blocktics.platform.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "wf_step_logs")
public class WorkflowStepLog extends BaseEntity {

    @Column(name = "instance_id", nullable = false)
    private UUID instanceId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "workflow_instance_id", nullable = false)
    private WorkflowInstance workflowInstance;

    @Column(name = "step_key", nullable = false)
    private String stepKey;

    @Column(name = "step_data", columnDefinition = "TEXT", nullable = false)
    private String stepData = "{}";

    @Column(name = "result_transition")
    private String resultTransition;

    public WorkflowStepLog() {
    }

    public WorkflowStepLog(UUID instanceId, WorkflowInstance workflowInstance,
                           String stepKey, String stepData, String resultTransition) {
        this.instanceId = instanceId;
        this.workflowInstance = workflowInstance;
        this.stepKey = stepKey;
        this.stepData = stepData != null ? stepData : "{}";
        this.resultTransition = resultTransition;
    }

    public UUID getInstanceId() {
        return instanceId;
    }

    public void setInstanceId(UUID instanceId) {
        this.instanceId = instanceId;
    }

    public WorkflowInstance getWorkflowInstance() {
        return workflowInstance;
    }

    public void setWorkflowInstance(WorkflowInstance workflowInstance) {
        this.workflowInstance = workflowInstance;
    }

    public String getStepKey() {
        return stepKey;
    }

    public void setStepKey(String stepKey) {
        this.stepKey = stepKey;
    }

    public String getStepData() {
        return stepData;
    }

    public void setStepData(String stepData) {
        this.stepData = stepData;
    }

    public String getResultTransition() {
        return resultTransition;
    }

    public void setResultTransition(String resultTransition) {
        this.resultTransition = resultTransition;
    }
}
