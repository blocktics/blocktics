package io.blocktics.apps.workflows.engine;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.workflows.domain.InstanceStatus;
import io.blocktics.apps.workflows.domain.StepType;
import io.blocktics.apps.workflows.domain.WorkflowStep;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScreenFlowResolverTest {

    private ScreenFlowResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new ScreenFlowResolver(new ObjectMapper());
    }

    @Test
    @DisplayName("Linear workflow advances to next step in orderIndex when no transitions are defined")
    void testLinearFallback() {
        WorkflowStep step1 = new WorkflowStep(null, "step_1", "Paso 1", StepType.SCREEN_FORM, 0, "{}", "{}");
        WorkflowStep step2 = new WorkflowStep(null, "step_2", "Paso 2", StepType.SCREEN_FORM, 1, "{}", "{}");
        List<WorkflowStep> allSteps = List.of(step1, step2);

        ScreenFlowResolver.StepResolution res = resolver.resolveNextStep(step1, Map.of(), allSteps);

        assertFalse(res.terminal());
        assertEquals("step_2", res.nextStepKey());
        assertEquals(InstanceStatus.IN_PROGRESS, res.status());
    }

    @Test
    @DisplayName("Linear workflow finishes with COMPLETED when last step has no transitions")
    void testLinearLastStepTerminal() {
        WorkflowStep step1 = new WorkflowStep(null, "step_1", "Paso 1", StepType.SCREEN_FORM, 0, "{}", "{}");
        List<WorkflowStep> allSteps = List.of(step1);

        ScreenFlowResolver.StepResolution res = resolver.resolveNextStep(step1, Map.of(), allSteps);

        assertTrue(res.terminal());
        assertNull(res.nextStepKey());
        assertEquals(InstanceStatus.COMPLETED, res.status());
    }

    @Test
    @DisplayName("Explicit onSuccess transition directs flow to target step")
    void testExplicitOnSuccess() {
        WorkflowStep step1 = new WorkflowStep(null, "step_1", "Paso 1", StepType.SCREEN_FORM, 0, "{}",
                "{\"onSuccess\":\"custom_target\"}");
        WorkflowStep step2 = new WorkflowStep(null, "step_2", "Paso 2", StepType.SCREEN_FORM, 1, "{}", "{}");

        ScreenFlowResolver.StepResolution res = resolver.resolveNextStep(step1, Map.of(), List.of(step1, step2));

        assertFalse(res.terminal());
        assertEquals("custom_target", res.nextStepKey());
    }

    @Test
    @DisplayName("Conditional rule matches when field value satisfies numeric operator (gte)")
    void testConditionalRuleMatch() {
        String transitions = """
            {
              "rules": [
                {
                  "field": "monto",
                  "operator": "gt",
                  "value": "1000",
                  "target": "aprobacion_gerente"
                }
              ],
              "onSuccess": "despacho"
            }
            """;
        WorkflowStep step1 = new WorkflowStep(null, "step_monto", "Monto", StepType.SCREEN_FORM, 0, "{}", transitions);

        // monto = 2500 -> should match rule
        ScreenFlowResolver.StepResolution matchRes = resolver.resolveNextStep(step1, Map.of("monto", "2500"), List.of(step1));
        assertFalse(matchRes.terminal());
        assertEquals("aprobacion_gerente", matchRes.nextStepKey());

        // monto = 500 -> should fall back to onSuccess (despacho)
        ScreenFlowResolver.StepResolution fallbackRes = resolver.resolveNextStep(step1, Map.of("monto", "500"), List.of(step1));
        assertFalse(fallbackRes.terminal());
        assertEquals("despacho", fallbackRes.nextStepKey());
    }

    @Test
    @DisplayName("Terminal tokens APPROVED and REJECTED update status appropriately")
    void testTerminalTokens() {
        WorkflowStep stepApprove = new WorkflowStep(null, "review", "Review", StepType.GATE_APPROVAL, 0, "{}",
                "{\"onSuccess\":\"APPROVED\"}");
        WorkflowStep stepReject = new WorkflowStep(null, "review", "Review", StepType.GATE_APPROVAL, 0, "{}",
                "{\"onSuccess\":\"REJECTED\"}");

        ScreenFlowResolver.StepResolution appRes = resolver.resolveNextStep(stepApprove, Map.of(), List.of(stepApprove));
        assertTrue(appRes.terminal());
        assertEquals(InstanceStatus.APPROVED, appRes.status());

        ScreenFlowResolver.StepResolution rejRes = resolver.resolveNextStep(stepReject, Map.of(), List.of(stepReject));
        assertTrue(rejRes.terminal());
        assertEquals(InstanceStatus.REJECTED, rejRes.status());
    }
}
