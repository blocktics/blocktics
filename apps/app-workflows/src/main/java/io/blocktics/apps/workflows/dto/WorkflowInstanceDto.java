package io.blocktics.apps.workflows.dto;

import io.blocktics.apps.workflows.domain.InstanceStatus;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

public class WorkflowInstanceDto {

    private UUID id;
    private UUID workflowId;
    private String workflowName;
    private String workflowSlug;
    private String currentStepKey;
    private String currentStepTitle;
    private InstanceStatus status;
    private Map<String, Object> contextData;
    private String submitterIp;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public WorkflowInstanceDto() {
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getWorkflowId() {
        return workflowId;
    }

    public void setWorkflowId(UUID workflowId) {
        this.workflowId = workflowId;
    }

    public String getWorkflowName() {
        return workflowName;
    }

    public void setWorkflowName(String workflowName) {
        this.workflowName = workflowName;
    }

    public String getWorkflowSlug() {
        return workflowSlug;
    }

    public void setWorkflowSlug(String workflowSlug) {
        this.workflowSlug = workflowSlug;
    }

    public String getCurrentStepKey() {
        return currentStepKey;
    }

    public void setCurrentStepKey(String currentStepKey) {
        this.currentStepKey = currentStepKey;
    }

    public String getCurrentStepTitle() {
        return currentStepTitle;
    }

    public void setCurrentStepTitle(String currentStepTitle) {
        this.currentStepTitle = currentStepTitle;
    }

    public InstanceStatus getStatus() {
        return status;
    }

    public void setStatus(InstanceStatus status) {
        this.status = status;
    }

    public Map<String, Object> getContextData() {
        return contextData;
    }

    public void setContextData(Map<String, Object> contextData) {
        this.contextData = contextData;
    }

    public String getSubmitterIp() {
        return submitterIp;
    }

    public void setSubmitterIp(String submitterIp) {
        this.submitterIp = submitterIp;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
