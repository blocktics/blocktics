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

@Entity
@Table(name = "wf_steps")
public class WorkflowStep extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "workflow_id", nullable = false)
    private WorkflowDefinition workflow;

    @Column(name = "step_key", nullable = false)
    private String stepKey;

    @Column(name = "title", nullable = false)
    private String title;

    @Enumerated(EnumType.STRING)
    @Column(name = "step_type", nullable = false)
    private StepType stepType = StepType.SCREEN_FORM;

    @Column(name = "order_index", nullable = false)
    private Integer orderIndex = 0;

    @Column(name = "schema_data", columnDefinition = "TEXT")
    private String schemaData = "{}";

    @Column(name = "transitions_json", columnDefinition = "TEXT")
    private String transitionsJson = "{}";

    public WorkflowStep() {
    }

    public WorkflowStep(WorkflowDefinition workflow, String stepKey, String title,
                        StepType stepType, Integer orderIndex, String schemaData, String transitionsJson) {
        this.workflow = workflow;
        this.stepKey = stepKey;
        this.title = title;
        this.stepType = stepType;
        this.orderIndex = orderIndex;
        this.schemaData = schemaData != null ? schemaData : "{}";
        this.transitionsJson = transitionsJson != null ? transitionsJson : "{}";
    }

    public WorkflowDefinition getWorkflow() {
        return workflow;
    }

    public void setWorkflow(WorkflowDefinition workflow) {
        this.workflow = workflow;
    }

    public String getStepKey() {
        return stepKey;
    }

    public void setStepKey(String stepKey) {
        this.stepKey = stepKey;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public StepType getStepType() {
        return stepType;
    }

    public void setStepType(StepType stepType) {
        this.stepType = stepType;
    }

    public Integer getOrderIndex() {
        return orderIndex;
    }

    public void setOrderIndex(Integer orderIndex) {
        this.orderIndex = orderIndex;
    }

    public String getSchemaData() {
        return schemaData;
    }

    public void setSchemaData(String schemaData) {
        this.schemaData = schemaData;
    }

    public String getTransitionsJson() {
        return transitionsJson;
    }

    public void setTransitionsJson(String transitionsJson) {
        this.transitionsJson = transitionsJson;
    }
}
