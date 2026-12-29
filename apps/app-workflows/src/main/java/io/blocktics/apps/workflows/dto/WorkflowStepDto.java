package io.blocktics.apps.workflows.dto;

import io.blocktics.apps.workflows.domain.StepType;

import java.util.UUID;

public class WorkflowStepDto {

    private UUID id;
    private String stepKey;
    private String title;
    private StepType stepType = StepType.SCREEN_FORM;
    private Integer orderIndex = 0;
    private String schemaData = "{}";
    private String transitionsJson = "{}";

    public WorkflowStepDto() {
    }

    public WorkflowStepDto(UUID id, String stepKey, String title, StepType stepType,
                           Integer orderIndex, String schemaData, String transitionsJson) {
        this.id = id;
        this.stepKey = stepKey;
        this.title = title;
        this.stepType = stepType;
        this.orderIndex = orderIndex;
        this.schemaData = schemaData;
        this.transitionsJson = transitionsJson;
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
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
