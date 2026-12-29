package io.blocktics.apps.workflows.engine;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.workflows.domain.InstanceStatus;
import io.blocktics.apps.workflows.domain.WorkflowStep;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
public class ScreenFlowResolver {

    private static final Logger log = LoggerFactory.getLogger(ScreenFlowResolver.class);
    private final ObjectMapper objectMapper;

    public ScreenFlowResolver(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public record StepResolution(
            boolean terminal,
            String nextStepKey,
            InstanceStatus status,
            String transitionLog
    ) {}

    public StepResolution resolveNextStep(
            WorkflowStep currentStep,
            Map<String, Object> context,
            List<WorkflowStep> allStepsOrdered
    ) {
        if (currentStep == null) {
            return new StepResolution(true, null, InstanceStatus.COMPLETED, "NO_STEP");
        }

        String transitionsJson = currentStep.getTransitionsJson();
        if (transitionsJson != null && !transitionsJson.isBlank() && !transitionsJson.equals("{}")) {
            try {
                JsonNode root = objectMapper.readTree(transitionsJson);

                // 1. Evaluate conditional rules if present
                JsonNode rulesNode = root.get("rules");
                if (rulesNode != null && rulesNode.isArray()) {
                    for (JsonNode rule : rulesNode) {
                        String field = rule.path("field").asString(null);
                        String operator = rule.path("operator").asString("eq").toLowerCase();
                        String targetValue = rule.path("value").asString("");
                        String targetStep = rule.path("target").asString(null);

                        if (field != null && targetStep != null && evaluateRule(context, field, operator, targetValue)) {
                            log.debug("Rule matched on step {}: field {} {} {} -> {}",
                                    currentStep.getStepKey(), field, operator, targetValue, targetStep);
                            return toResolution(targetStep, "RULE_MATCH: " + field + " " + operator + " " + targetValue);
                        }
                    }
                }

                // 2. Check explicit onSuccess or default transition
                if (root.hasNonNull("onSuccess")) {
                    String target = root.get("onSuccess").asString("");
                    return toResolution(target, "ON_SUCCESS");
                }
                if (root.hasNonNull("default")) {
                    String target = root.get("default").asString("");
                    return toResolution(target, "DEFAULT");
                }
            } catch (Exception e) {
                log.error("Failed to parse transitionsJson on step {}: {}", currentStep.getStepKey(), e.getMessage());
            }
        }

        // 3. Fallback: linear sequence by orderIndex
        if (allStepsOrdered != null && !allStepsOrdered.isEmpty()) {
            int currentIndex = -1;
            for (int i = 0; i < allStepsOrdered.size(); i++) {
                if (Objects.equals(allStepsOrdered.get(i).getStepKey(), currentStep.getStepKey())) {
                    currentIndex = i;
                    break;
                }
            }

            if (currentIndex >= 0 && currentIndex + 1 < allStepsOrdered.size()) {
                WorkflowStep nextStep = allStepsOrdered.get(currentIndex + 1);
                return new StepResolution(false, nextStep.getStepKey(), InstanceStatus.IN_PROGRESS, "ORDER_NEXT: " + nextStep.getStepKey());
            }
        }

        // 4. No more steps -> Terminal Complete
        return new StepResolution(true, null, InstanceStatus.COMPLETED, "TERMINAL_END");
    }

    private boolean evaluateRule(Map<String, Object> context, String fieldPath, String operator, String targetValue) {
        Object actualVal = resolveFieldValue(context, fieldPath);

        return switch (operator) {
            case "eq", "equals" -> actualVal != null && actualVal.toString().equalsIgnoreCase(targetValue);
            case "neq", "not_equals" -> actualVal == null || !actualVal.toString().equalsIgnoreCase(targetValue);
            case "gt" -> compareNumbers(actualVal, targetValue) > 0;
            case "gte" -> compareNumbers(actualVal, targetValue) >= 0;
            case "lt" -> compareNumbers(actualVal, targetValue) < 0;
            case "lte" -> compareNumbers(actualVal, targetValue) <= 0;
            case "contains" -> actualVal != null && actualVal.toString().toLowerCase().contains(targetValue.toLowerCase());
            case "exists" -> actualVal != null && !actualVal.toString().isBlank();
            case "empty" -> actualVal == null || actualVal.toString().isBlank();
            default -> false;
        };
    }

    private Object resolveFieldValue(Map<String, Object> context, String fieldPath) {
        if (context == null || fieldPath == null) {
            return null;
        }
        if (context.containsKey(fieldPath)) {
            return context.get(fieldPath);
        }
        // Support simple dot notation: e.g. "user.age"
        String[] parts = fieldPath.split("\\.");
        Object current = context;
        for (String part : parts) {
            if (current instanceof Map<?, ?> map) {
                current = map.get(part);
            } else {
                return null;
            }
        }
        return current;
    }

    private int compareNumbers(Object actual, String target) {
        if (actual == null || target == null || target.isBlank()) {
            return -1;
        }
        try {
            BigDecimal n1 = new BigDecimal(actual.toString().trim());
            BigDecimal n2 = new BigDecimal(target.trim());
            return n1.compareTo(n2);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private StepResolution toResolution(String target, String logInfo) {
        if (target == null || target.isBlank()) {
            return new StepResolution(true, null, InstanceStatus.COMPLETED, logInfo + " -> COMPLETED");
        }
        String upper = target.toUpperCase();
        return switch (upper) {
            case "TERMINAL", "COMPLETE", "COMPLETED", "END" ->
                    new StepResolution(true, null, InstanceStatus.COMPLETED, logInfo + " -> " + upper);
            case "APPROVED" ->
                    new StepResolution(true, null, InstanceStatus.APPROVED, logInfo + " -> APPROVED");
            case "REJECTED" ->
                    new StepResolution(true, null, InstanceStatus.REJECTED, logInfo + " -> REJECTED");
            case "AMENDMENT" ->
                    new StepResolution(true, null, InstanceStatus.AMENDMENT, logInfo + " -> AMENDMENT");
            default ->
                    new StepResolution(false, target, InstanceStatus.IN_PROGRESS, logInfo + " -> STEP " + target);
        };
    }
}
