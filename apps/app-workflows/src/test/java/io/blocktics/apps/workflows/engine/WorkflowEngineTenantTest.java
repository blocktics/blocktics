package io.blocktics.apps.workflows.engine;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.workflows.domain.InstanceStatus;
import io.blocktics.apps.workflows.domain.StepType;
import io.blocktics.apps.workflows.domain.WorkflowDefinition;
import io.blocktics.apps.workflows.domain.WorkflowInstance;
import io.blocktics.apps.workflows.domain.WorkflowStatus;
import io.blocktics.apps.workflows.domain.WorkflowStep;
import io.blocktics.apps.workflows.dto.StepExecutionResult;
import io.blocktics.apps.workflows.dto.StepSubmissionRequest;
import io.blocktics.apps.workflows.event.WorkflowCompletedEvent;
import io.blocktics.apps.workflows.repository.WorkflowDefinitionRepository;
import io.blocktics.apps.workflows.repository.WorkflowInstanceRepository;
import io.blocktics.apps.workflows.repository.WorkflowStepLogRepository;
import io.blocktics.apps.workflows.repository.WorkflowStepRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkflowEngineTenantTest {

    private WorkflowDefinitionRepository definitionRepository;
    private WorkflowStepRepository stepRepository;
    private WorkflowInstanceRepository instanceRepository;
    private WorkflowStepLogRepository stepLogRepository;
    private ScreenFlowResolver screenFlowResolver;
    private PlatformAPI platformAPI;
    private ObjectMapper objectMapper;
    private WorkflowEngine workflowEngine;

    private final UUID tenantId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        definitionRepository = mock(WorkflowDefinitionRepository.class);
        stepRepository = mock(WorkflowStepRepository.class);
        instanceRepository = mock(WorkflowInstanceRepository.class);
        stepLogRepository = mock(WorkflowStepLogRepository.class);
        platformAPI = mock(PlatformAPI.class);
        objectMapper = new ObjectMapper();
        screenFlowResolver = new ScreenFlowResolver(objectMapper);

        when(platformAPI.currentTenant()).thenReturn(new TenantContext(tenantId, "test.blocktics.io", null));

        workflowEngine = new WorkflowEngine(
                definitionRepository,
                stepRepository,
                instanceRepository,
                stepLogRepository,
                screenFlowResolver,
                platformAPI,
                objectMapper
        );
    }

    @Test
    @DisplayName("startBySlug fails if workflow is not PUBLISHED")
    void testStartFailsIfNotPublished() {
        WorkflowDefinition draftDef = new WorkflowDefinition(tenantId, "Draft Flow", "draft-flow", "Desc");
        draftDef.setStatus(WorkflowStatus.DRAFT);

        when(definitionRepository.findBySlugAndInstanceId("draft-flow", tenantId))
                .thenReturn(Optional.of(draftDef));

        assertThrows(IllegalStateException.class, () ->
                workflowEngine.startBySlug("draft-flow", null, "sess-123", "127.0.0.1"));
    }

    @Test
    @DisplayName("startBySlug initializes instance with first step and IN_PROGRESS status")
    void testStartSuccess() {
        WorkflowDefinition pubDef = new WorkflowDefinition(tenantId, "Pub Flow", "pub-flow", "Desc");
        pubDef.setStatus(WorkflowStatus.PUBLISHED);

        WorkflowStep step1 = new WorkflowStep(pubDef, "step_init", "Paso Inicial", StepType.SCREEN_FORM, 0, "{}", "{}");
        when(definitionRepository.findBySlugAndInstanceId("pub-flow", tenantId)).thenReturn(Optional.of(pubDef));
        when(stepRepository.findByWorkflowIdOrderByOrderIndexAsc(pubDef.getId())).thenReturn(List.of(step1));
        when(instanceRepository.save(any(WorkflowInstance.class))).thenAnswer(i -> i.getArgument(0));

        WorkflowInstance instance = workflowEngine.startBySlug("pub-flow", null, "sess-1", "127.0.0.1");

        assertNotNull(instance);
        assertEquals(tenantId, instance.getInstanceId());
        assertEquals("step_init", instance.getCurrentStepKey());
        assertEquals(InstanceStatus.IN_PROGRESS, instance.getStatus());
    }

    @Test
    @DisplayName("submitStep enforces zero-trust: rejects submission for incorrect stepKey")
    void testZeroTrustStepMismatch() {
        UUID instId = UUID.randomUUID();
        WorkflowDefinition def = new WorkflowDefinition(tenantId, "Flow", "flow", "Desc");
        WorkflowInstance instance = new WorkflowInstance(tenantId, def, null, "s", "step_A", "127.0.0.1");

        when(instanceRepository.findByIdAndInstanceId(instId, tenantId)).thenReturn(Optional.of(instance));

        // Submitting for step_B while current is step_A -> must reject!
        StepSubmissionRequest req = new StepSubmissionRequest(Map.of(), "next");
        assertThrows(IllegalArgumentException.class, () ->
                workflowEngine.submitStep(instId, "step_B", req, "127.0.0.1"));
    }

    @Test
    @DisplayName("submitStep validates required fields against schema and returns errors without advancing")
    void testSchemaValidationFailure() {
        UUID instId = UUID.randomUUID();
        WorkflowDefinition def = new WorkflowDefinition(tenantId, "Flow", "flow", "Desc");
        WorkflowInstance instance = new WorkflowInstance(tenantId, def, null, "s", "step_form", "127.0.0.1");

        String schema = """
            {
              "fields": [
                { "name": "email", "label": "Correo", "type": "email", "required": true }
              ]
            }
            """;
        WorkflowStep step = new WorkflowStep(def, "step_form", "Formulario", StepType.SCREEN_FORM, 0, schema, "{}");

        when(instanceRepository.findByIdAndInstanceId(instId, tenantId)).thenReturn(Optional.of(instance));
        when(stepRepository.findByWorkflowIdOrderByOrderIndexAsc(def.getId())).thenReturn(List.of(step));

        // Missing required field
        StepSubmissionRequest req = new StepSubmissionRequest(Map.of(), "next");
        StepExecutionResult res = workflowEngine.submitStep(instId, "step_form", req, "127.0.0.1");

        assertTrue(res.hasErrors());
        assertTrue(res.getFieldErrors().containsKey("email"));
    }

    @Test
    @DisplayName("submitStep completes workflow and fires WorkflowCompletedEvent on final step")
    void testWorkflowTerminalCompletion() {
        UUID instId = UUID.randomUUID();
        WorkflowDefinition def = new WorkflowDefinition(tenantId, "Flow", "flow", "Desc");
        WorkflowInstance instance = new WorkflowInstance(tenantId, def, null, "s", "step_final", "127.0.0.1");

        WorkflowStep step = new WorkflowStep(def, "step_final", "Final", StepType.SCREEN_FORM, 0, "{}", "{}");

        when(instanceRepository.findByIdAndInstanceId(instId, tenantId)).thenReturn(Optional.of(instance));
        when(stepRepository.findByWorkflowIdOrderByOrderIndexAsc(def.getId())).thenReturn(List.of(step));
        when(instanceRepository.save(any(WorkflowInstance.class))).thenAnswer(i -> i.getArgument(0));

        StepSubmissionRequest req = new StepSubmissionRequest(Map.of("campo", "valor"), "next");
        StepExecutionResult res = workflowEngine.submitStep(instId, "step_final", req, "127.0.0.1");

        assertTrue(res.isTerminal());
        assertEquals(InstanceStatus.COMPLETED, res.getStatus());
        verify(platformAPI).publishEvent(any(WorkflowCompletedEvent.class));
    }
}
