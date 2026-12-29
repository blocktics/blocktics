package io.blocktics.apps.workflows.dto;

import java.util.HashMap;
import java.util.Map;

public class StepSubmissionRequest {

    private Map<String, Object> data = new HashMap<>();
    private String action = "next";

    public StepSubmissionRequest() {
    }

    public StepSubmissionRequest(Map<String, Object> data, String action) {
        this.data = data != null ? data : new HashMap<>();
        this.action = action != null ? action : "next";
    }

    public Map<String, Object> getData() {
        return data;
    }

    public void setData(Map<String, Object> data) {
        this.data = data;
    }

    public String getAction() {
        return action;
    }

    public void setAction(String action) {
        this.action = action;
    }
}
