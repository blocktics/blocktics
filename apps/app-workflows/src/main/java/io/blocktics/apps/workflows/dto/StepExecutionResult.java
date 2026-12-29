package io.blocktics.apps.workflows.dto;

import io.blocktics.apps.workflows.domain.InstanceStatus;

import java.util.HashMap;
import java.util.Map;

public class StepExecutionResult {

    private boolean terminal;
    private String nextStepKey;
    private InstanceStatus status;
    private String message;
    private Map<String, String> fieldErrors = new HashMap<>();

    public StepExecutionResult() {
    }

    public static StepExecutionResult success(String nextStepKey, InstanceStatus status, String message) {
        StepExecutionResult res = new StepExecutionResult();
        res.setTerminal(false);
        res.setNextStepKey(nextStepKey);
        res.setStatus(status);
        res.setMessage(message);
        return res;
    }

    public static StepExecutionResult completed(String message) {
        StepExecutionResult res = new StepExecutionResult();
        res.setTerminal(true);
        res.setNextStepKey(null);
        res.setStatus(InstanceStatus.COMPLETED);
        res.setMessage(message);
        return res;
    }

    public static StepExecutionResult terminalStatus(InstanceStatus status, String message) {
        StepExecutionResult res = new StepExecutionResult();
        res.setTerminal(true);
        res.setNextStepKey(null);
        res.setStatus(status);
        res.setMessage(message);
        return res;
    }

    public static StepExecutionResult validationFailure(Map<String, String> errors) {
        StepExecutionResult res = new StepExecutionResult();
        res.setTerminal(false);
        res.setFieldErrors(errors != null ? errors : new HashMap<>());
        res.setMessage("Validation failed");
        return res;
    }

    public boolean hasErrors() {
        return fieldErrors != null && !fieldErrors.isEmpty();
    }

    public boolean isTerminal() {
        return terminal;
    }

    public void setTerminal(boolean terminal) {
        this.terminal = terminal;
    }

    public String getNextStepKey() {
        return nextStepKey;
    }

    public void setNextStepKey(String nextStepKey) {
        this.nextStepKey = nextStepKey;
    }

    public InstanceStatus getStatus() {
        return status;
    }

    public void setStatus(InstanceStatus status) {
        this.status = status;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public Map<String, String> getFieldErrors() {
        return fieldErrors;
    }

    public void setFieldErrors(Map<String, String> fieldErrors) {
        this.fieldErrors = fieldErrors;
    }
}
