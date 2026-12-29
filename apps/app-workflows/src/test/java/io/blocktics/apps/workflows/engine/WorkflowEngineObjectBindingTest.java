package io.blocktics.apps.workflows.engine;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.workflows.domain.StepType;
import io.blocktics.apps.workflows.domain.WorkflowDefinition;
import io.blocktics.apps.workflows.domain.WorkflowInstance;
import io.blocktics.apps.workflows.domain.WorkflowStep;
import io.blocktics.apps.workflows.dto.StepExecutionResult;
import io.blocktics.apps.workflows.dto.StepSubmissionRequest;
import io.blocktics.apps.workflows.repository.WorkflowDefinitionRepository;
import io.blocktics.apps.workflows.repository.WorkflowInstanceRepository;
import io.blocktics.apps.workflows.repository.WorkflowStepLogRepository;
import io.blocktics.apps.workflows.repository.WorkflowStepRepository;
import io.blocktics.platform.api.ObjectDataAPI;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

class WorkflowEngineObjectBindingTest {

    private WorkflowDefinitionRepository definitionRepository;
    private WorkflowStepRepository stepRepository;
    private WorkflowInstanceRepository instanceRepository;
    private WorkflowStepLogRepository stepLogRepository;
    private PlatformAPI platformAPI;
    private ObjectDataAPI objectDataAPI;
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
        objectDataAPI = mock(ObjectDataAPI.class);
        objectMapper = new ObjectMapper();
        ScreenFlowResolver resolver = new ScreenFlowResolver(objectMapper);

        when(platformAPI.currentTenant()).thenReturn(new TenantContext(tenantId, "test.blocktics.io", null));
        when(instanceRepository.save(any(WorkflowInstance.class))).thenAnswer(i -> i.getArgument(0));

        workflowEngine = new WorkflowEngine(
                definitionRepository,
                stepRepository,
                instanceRepository,
                stepLogRepository,
                resolver,
                platformAPI,
                objectMapper,
                objectDataAPI
        );
    }

    @Test
    @DisplayName("CREATE binding persists record and stores _object_<code>_id in workflow context")
    void testCreateBinding() {
        UUID instId = UUID.randomUUID();
        UUID createdRecordId = UUID.randomUUID();
        WorkflowDefinition def = new WorkflowDefinition(tenantId, "Registro Paciente", "reg-paciente", "Desc");
        WorkflowInstance instance = new WorkflowInstance(tenantId, def, null, "s", "step_create", "127.0.0.1");

        String schema = """
            {
              "objectBinding": { "objectCode": "paciente", "operation": "CREATE" },
              "fields": [
                { "name": "nombre", "label": "Nombre", "type": "text", "required": true }
              ]
            }
            """;
        WorkflowStep step = new WorkflowStep(def, "step_create", "Crear", StepType.SCREEN_FORM, 0, schema, "{\"onSuccess\":\"TERMINAL\"}");

        when(instanceRepository.findByIdAndInstanceId(instId, tenantId)).thenReturn(Optional.of(instance));
        when(stepRepository.findByWorkflowIdOrderByOrderIndexAsc(def.getId())).thenReturn(List.of(step));
        when(objectDataAPI.createEntry(eq(tenantId), isNull(), eq("paciente"), any())).thenReturn(Map.of("id", createdRecordId, "nombre", "Ana"));

        StepExecutionResult res = workflowEngine.submitStep(instId, "step_create", new StepSubmissionRequest(Map.of("nombre", "Ana"), "next"), "127.0.0.1");

        assertFalse(res.hasErrors());
        assertTrue(res.isTerminal());
        Map<String, Object> ctx = workflowEngine.parseContextData(instance.getContextData());
        assertEquals(createdRecordId.toString(), ctx.get("_object_paciente_id"));
        assertEquals(true, ctx.get("_object_found"));
    }

    @Test
    @DisplayName("VALIDATE binding loads normalized record fields, strips system columns, and branches on _object_found")
    void testValidateBindingFoundAndBranch() {
        UUID instId = UUID.randomUUID();
        UUID recordId = UUID.randomUUID();
        WorkflowDefinition def = new WorkflowDefinition(tenantId, "Consulta", "consulta", "Desc");
        WorkflowInstance instance = new WorkflowInstance(tenantId, def, null, "s", "step_lookup", "127.0.0.1");

        String schema = """
            {
              "objectBinding": { "objectCode": "paciente", "operation": "VALIDATE", "lookupField": "documento" },
              "fields": [
                { "name": "documento", "label": "Documento", "type": "text", "required": true }
              ]
            }
            """;
        String transitions = """
            {
              "onSuccess": "step_nuevo",
              "rules": [
                { "field": "_object_found", "operator": "eq", "value": "true", "target": "step_existente" }
              ]
            }
            """;
        WorkflowStep step1 = new WorkflowStep(def, "step_lookup", "Buscar", StepType.SCREEN_FORM, 0, schema, transitions);
        WorkflowStep step2 = new WorkflowStep(def, "step_existente", "Existente", StepType.SCREEN_FORM, 1, "{}", "{}");
        WorkflowStep step3 = new WorkflowStep(def, "step_nuevo", "Nuevo", StepType.SCREEN_FORM, 2, "{}", "{}");

        Map<String, Object> dbRow = new LinkedHashMap<>();
        dbRow.put("id", recordId);
        dbRow.put("instance_id", tenantId);
        dbRow.put("created_at", Timestamp.from(Instant.now()));
        dbRow.put("documento", "12345");
        dbRow.put("nombre", "Carlos");
        dbRow.put("fecha_nacimiento", Date.valueOf(LocalDate.of(1990, 5, 20)));

        when(instanceRepository.findByIdAndInstanceId(instId, tenantId)).thenReturn(Optional.of(instance));
        when(stepRepository.findByWorkflowIdOrderByOrderIndexAsc(def.getId())).thenReturn(List.of(step1, step2, step3));
        when(objectDataAPI.findFirstByField(tenantId, "paciente", "documento", "12345")).thenReturn(Optional.of(dbRow));

        StepExecutionResult res = workflowEngine.submitStep(instId, "step_lookup", new StepSubmissionRequest(Map.of("documento", "12345"), "next"), "127.0.0.1");

        assertFalse(res.hasErrors());
        assertEquals("step_existente", res.getNextStepKey());
        Map<String, Object> ctx = workflowEngine.parseContextData(instance.getContextData());
        assertEquals("Carlos", ctx.get("nombre"));
        assertEquals("1990-05-20", ctx.get("fecha_nacimiento"));
        assertEquals(recordId.toString(), ctx.get("_object_paciente_id"));
        assertFalse(ctx.containsKey("created_at"));
        assertFalse(ctx.containsKey("instance_id"));
    }

    @Test
    @DisplayName("VALIDATE binding sets _object_found=false when not found and follows fallback route")
    void testValidateBindingNotFound() {
        UUID instId = UUID.randomUUID();
        WorkflowDefinition def = new WorkflowDefinition(tenantId, "Consulta", "consulta", "Desc");
        WorkflowInstance instance = new WorkflowInstance(tenantId, def, null, "s", "step_lookup", "127.0.0.1");

        String schema = """
            {
              "objectBinding": { "objectCode": "paciente", "operation": "VALIDATE", "lookupField": "documento" },
              "fields": [
                { "name": "documento", "label": "Documento", "type": "text", "required": true }
              ]
            }
            """;
        String transitions = """
            {
              "onSuccess": "step_nuevo",
              "rules": [
                { "field": "_object_found", "operator": "eq", "value": "true", "target": "step_existente" }
              ]
            }
            """;
        WorkflowStep step1 = new WorkflowStep(def, "step_lookup", "Buscar", StepType.SCREEN_FORM, 0, schema, transitions);
        WorkflowStep step2 = new WorkflowStep(def, "step_existente", "Existente", StepType.SCREEN_FORM, 1, "{}", "{}");
        WorkflowStep step3 = new WorkflowStep(def, "step_nuevo", "Nuevo", StepType.SCREEN_FORM, 2, "{}", "{}");

        when(instanceRepository.findByIdAndInstanceId(instId, tenantId)).thenReturn(Optional.of(instance));
        when(stepRepository.findByWorkflowIdOrderByOrderIndexAsc(def.getId())).thenReturn(List.of(step1, step2, step3));
        when(objectDataAPI.findFirstByField(tenantId, "paciente", "documento", "99999")).thenReturn(Optional.empty());

        StepExecutionResult res = workflowEngine.submitStep(instId, "step_lookup", new StepSubmissionRequest(Map.of("documento", "99999"), "next"), "127.0.0.1");

        assertFalse(res.hasErrors());
        assertEquals("step_nuevo", res.getNextStepKey());
        Map<String, Object> ctx = workflowEngine.parseContextData(instance.getContextData());
        assertEquals(false, ctx.get("_object_found"));
    }

    @Test
    @DisplayName("UPSERT binding updates existing record when found by lookupField")
    void testUpsertUpdatesExisting() {
        UUID instId = UUID.randomUUID();
        UUID existingId = UUID.randomUUID();
        WorkflowDefinition def = new WorkflowDefinition(tenantId, "Upsert", "upsert", "Desc");
        WorkflowInstance instance = new WorkflowInstance(tenantId, def, null, "s", "step_upsert", "127.0.0.1");

        String schema = """
            {
              "objectBinding": { "objectCode": "paciente", "operation": "UPSERT", "lookupField": "documento" },
              "fields": [
                { "name": "documento", "label": "Documento", "type": "text", "required": true },
                { "name": "telefono", "label": "Teléfono", "type": "phone", "required": false }
              ]
            }
            """;
        WorkflowStep step = new WorkflowStep(def, "step_upsert", "Upsert", StepType.SCREEN_FORM, 0, schema, "{\"onSuccess\":\"TERMINAL\"}");

        when(instanceRepository.findByIdAndInstanceId(instId, tenantId)).thenReturn(Optional.of(instance));
        when(stepRepository.findByWorkflowIdOrderByOrderIndexAsc(def.getId())).thenReturn(List.of(step));
        when(objectDataAPI.findFirstByField(tenantId, "paciente", "documento", "12345")).thenReturn(Optional.of(Map.of("id", existingId)));
        when(objectDataAPI.updateEntry(eq(tenantId), eq("paciente"), eq(existingId), any())).thenReturn(Optional.of(Map.of("id", existingId)));

        StepExecutionResult res = workflowEngine.submitStep(
                instId, "step_upsert",
                new StepSubmissionRequest(Map.of("documento", "12345", "telefono", "3001234567"), "next"),
                "127.0.0.1"
        );

        assertFalse(res.hasErrors());
        verify(objectDataAPI).updateEntry(eq(tenantId), eq("paciente"), eq(existingId), any());
        verify(objectDataAPI, never()).createEntry(eq(tenantId), any(), any(), any());
    }

    @Test
    @DisplayName("UPDATE binding returns validation error when target record does not exist")
    void testUpdateReturnsErrorWhenNotFound() {
        UUID instId = UUID.randomUUID();
        WorkflowDefinition def = new WorkflowDefinition(tenantId, "Update", "update", "Desc");
        WorkflowInstance instance = new WorkflowInstance(tenantId, def, null, "s", "step_upd", "127.0.0.1");

        String schema = """
            {
              "objectBinding": { "objectCode": "paciente", "operation": "UPDATE", "lookupField": "documento" },
              "fields": [
                { "name": "documento", "label": "Documento", "type": "text", "required": true }
              ]
            }
            """;
        WorkflowStep step = new WorkflowStep(def, "step_upd", "Actualizar", StepType.SCREEN_FORM, 0, schema, "{\"onSuccess\":\"TERMINAL\"}");

        when(instanceRepository.findByIdAndInstanceId(instId, tenantId)).thenReturn(Optional.of(instance));
        when(stepRepository.findByWorkflowIdOrderByOrderIndexAsc(def.getId())).thenReturn(List.of(step));
        when(objectDataAPI.findFirstByField(tenantId, "paciente", "documento", "00000")).thenReturn(Optional.empty());

        StepExecutionResult res = workflowEngine.submitStep(instId, "step_upd", new StepSubmissionRequest(Map.of("documento", "00000"), "next"), "127.0.0.1");

        assertTrue(res.hasErrors());
        assertTrue(res.getFieldErrors().containsKey("_object"));
    }

    @Test
    @DisplayName("Read-only (mode=show) required fields are skipped during validation")
    void testShowModeSkipsRequiredValidation() {
        UUID instId = UUID.randomUUID();
        WorkflowDefinition def = new WorkflowDefinition(tenantId, "Resumen", "resumen", "Desc");
        WorkflowInstance instance = new WorkflowInstance(tenantId, def, null, "s", "step_show", "127.0.0.1");

        String schema = """
            {
              "fields": [
                { "name": "nombre", "label": "Nombre", "type": "text", "required": true, "mode": "show" }
              ]
            }
            """;
        WorkflowStep step = new WorkflowStep(def, "step_show", "Resumen", StepType.SCREEN_FORM, 0, schema, "{\"onSuccess\":\"TERMINAL\"}");

        when(instanceRepository.findByIdAndInstanceId(instId, tenantId)).thenReturn(Optional.of(instance));
        when(stepRepository.findByWorkflowIdOrderByOrderIndexAsc(def.getId())).thenReturn(List.of(step));

        StepExecutionResult res = workflowEngine.submitStep(instId, "step_show", new StepSubmissionRequest(Map.of(), "next"), "127.0.0.1");

        assertFalse(res.hasErrors());
        assertTrue(res.isTerminal());
    }

    @Test
    @DisplayName("startBySlug preloads Dynamic Object entry into initial context when entryId is provided")
    void testStartBySlugPreloadsObjectEntry() {
        UUID entryId = UUID.randomUUID();
        WorkflowDefinition def = new WorkflowDefinition(tenantId, "Gestionar PQRS", "gestionar-pqrs", "Desc");
        def.setStatus(io.blocktics.apps.workflows.domain.WorkflowStatus.PUBLISHED);

        String schema = """
            {
              "objectBinding": { "objectCode": "solicitud_pqrs", "operation": "UPDATE" },
              "fields": [
                { "name": "asunto", "label": "Asunto", "type": "text", "required": true },
                { "name": "estado", "label": "Estado", "type": "select" }
              ]
            }
            """;
        WorkflowStep step = new WorkflowStep(def, "step_edit", "Editar", StepType.SCREEN_FORM, 0, schema, "{\"onSuccess\":\"TERMINAL\"}");

        when(definitionRepository.findBySlugAndInstanceId("gestionar-pqrs", tenantId)).thenReturn(Optional.of(def));
        when(stepRepository.findByWorkflowIdOrderByOrderIndexAsc(def.getId())).thenReturn(List.of(step));
        Map<String, Object> existing = new LinkedHashMap<>();
        existing.put("id", entryId);
        existing.put("instance_id", tenantId);
        existing.put("asunto", "Demora en factura");
        existing.put("estado", "ABIERTA");
        when(objectDataAPI.getEntry(tenantId, "solicitud_pqrs", entryId)).thenReturn(Optional.of(existing));

        WorkflowInstance started = workflowEngine.startBySlug("gestionar-pqrs", null, "sess-1", "127.0.0.1", null, entryId);
        Map<String, Object> ctx = workflowEngine.parseContextData(started.getContextData());

        assertEquals("Demora en factura", ctx.get("asunto"));
        assertEquals("ABIERTA", ctx.get("estado"));
        assertEquals(entryId.toString(), ctx.get("_object_solicitud_pqrs_id"));
        assertEquals(true, ctx.get("_object_found"));
        assertNull(ctx.get("instance_id"));
    }

    @Test
    @DisplayName("startBySlug enforces AUTHENTICATED and ROLE access policies")
    void testStartBySlugEnforcesAccessPolicy() {
        WorkflowDefinition authDef = new WorkflowDefinition(tenantId, "Flujo Interno", "flujo-interno", "Desc");
        authDef.setStatus(io.blocktics.apps.workflows.domain.WorkflowStatus.PUBLISHED);
        authDef.setSettingsJson("{\"accessPolicy\":\"AUTHENTICATED\"}");

        when(definitionRepository.findBySlugAndInstanceId("flujo-interno", tenantId)).thenReturn(Optional.of(authDef));

        assertThrows(IllegalStateException.class,
                () -> workflowEngine.startBySlug("flujo-interno", null, "sess-1", "127.0.0.1"));
    }

    @Test
    @DisplayName("ACTION_LOGIC executes automatically, pauses at GATE_APPROVAL, and resolveApprovalGate updates Dynamic Object")
    void testActionLogicChainingAndApprovalGateResolution() {
        UUID instId = UUID.randomUUID();
        UUID recordId = UUID.randomUUID();
        UUID reviewerId = UUID.randomUUID();

        WorkflowDefinition def = new WorkflowDefinition(tenantId, "Solicitud Permiso", "solicitud-permiso", "Desc");
        def.setStatus(io.blocktics.apps.workflows.domain.WorkflowStatus.PUBLISHED);
        WorkflowInstance instance = new WorkflowInstance(tenantId, def, null, "s", "step_form", "127.0.0.1");

        WorkflowStep formStep = new WorkflowStep(def, "step_form", "Formulario", StepType.SCREEN_FORM, 0,
                "{\"fields\":[{\"name\":\"motivo\",\"label\":\"Motivo\",\"type\":\"text\",\"required\":true}]}",
                "{\"onSuccess\":\"step_auto_create\"}");
        WorkflowStep autoStep = new WorkflowStep(def, "step_auto_create", "Crear en BD", StepType.ACTION_LOGIC, 1,
                "{\"setValues\":{\"estado\":\"PENDIENTE\"},\"objectBinding\":{\"objectCode\":\"permiso\",\"operation\":\"CREATE\"}}",
                "{\"onSuccess\":\"step_gate\"}");
        WorkflowStep gateStep = new WorkflowStep(def, "step_gate", "Aprobación Jefatura", StepType.GATE_APPROVAL, 2,
                "{\"onApproveSetValues\":{\"estado\":\"APROBADO\"},\"onRejectSetValues\":{\"estado\":\"RECHAZADO\"},\"objectBinding\":{\"objectCode\":\"permiso\",\"operation\":\"UPDATE\"}}",
                "{\"onApprove\":\"APPROVED\",\"onReject\":\"REJECTED\"}");

        List<WorkflowStep> steps = List.of(formStep, autoStep, gateStep);
        when(instanceRepository.findByIdAndInstanceId(instId, tenantId)).thenReturn(Optional.of(instance));
        when(stepRepository.findByWorkflowIdOrderByOrderIndexAsc(def.getId())).thenReturn(steps);
        when(objectDataAPI.createEntry(eq(tenantId), isNull(), eq("permiso"), any())).thenReturn(Map.of("id", recordId, "estado", "PENDIENTE"));
        when(objectDataAPI.updateEntry(eq(tenantId), eq("permiso"), eq(recordId), any())).thenReturn(Optional.of(Map.of("id", recordId, "estado", "APROBADO")));

        // 1. User submits form -> ACTION_LOGIC auto-creates record with estado=PENDIENTE -> pauses at GATE_APPROVAL
        StepExecutionResult submitRes = workflowEngine.submitStep(instId, "step_form",
                new StepSubmissionRequest(Map.of("motivo", "Cita médica"), "next"), "127.0.0.1");

        assertFalse(submitRes.hasErrors());
        assertFalse(submitRes.isTerminal());
        assertEquals(io.blocktics.apps.workflows.domain.InstanceStatus.PENDING_REVIEW, submitRes.getStatus());
        assertEquals("step_gate", instance.getCurrentStepKey());
        verify(objectDataAPI).createEntry(eq(tenantId), isNull(), eq("permiso"), argThat(m -> "PENDIENTE".equals(m.get("estado")) && "Cita médica".equals(m.get("motivo"))));

        // 2. Reviewer approves gate -> updates Dynamic Object estado=APROBADO -> terminal APPROVED
        StepExecutionResult gateRes = workflowEngine.resolveApprovalGate(instId, "APPROVED", "Autorizado", reviewerId);

        assertFalse(gateRes.hasErrors());
        assertTrue(gateRes.isTerminal());
        assertEquals(io.blocktics.apps.workflows.domain.InstanceStatus.APPROVED, gateRes.getStatus());
        verify(objectDataAPI).updateEntry(eq(tenantId), eq("permiso"), eq(recordId), argThat(m -> "APROBADO".equals(m.get("estado")) && "APPROVED".equals(m.get("_approval_decision"))));
    }
}
