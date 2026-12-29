package io.blocktics.apps.workflows.service;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.workflows.domain.WorkflowStatus;
import io.blocktics.apps.workflows.dto.WorkflowDefinitionDto;
import io.blocktics.platform.api.MicroAppScaffolderAPI;
import io.blocktics.platform.api.ObjectDataAPI;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class WorkflowMicroAppScaffolderTest {

    @Test
    void scaffoldsCreateAndManagePublishedWorkflowsIdempotently() {
        WorkflowService workflowService = mock(WorkflowService.class);
        WorkflowMicroAppScaffolder scaffolder = new WorkflowMicroAppScaffolder(workflowService, new ObjectMapper());

        ObjectDataAPI.ObjectSummary obj = new ObjectDataAPI.ObjectSummary(
                "cita_medica",
                "Cita Médica",
                "Citas Médicas",
                "obj_12345678_cita",
                List.of(
                        Map.of("name", "paciente", "label", "Paciente", "type", "text", "required", true),
                        Map.of("name", "fecha", "label", "Fecha", "type", "date", "required", true)
                )
        );

        when(workflowService.findBySlug("crear-cita_medica")).thenReturn(Optional.empty());
        when(workflowService.findBySlug("gestionar-cita_medica")).thenReturn(Optional.empty());
        when(workflowService.create(any())).thenAnswer(i -> i.getArgument(0));

        MicroAppScaffolderAPI.WorkflowScaffoldResult res = scaffolder.scaffoldWorkflowsForObject(obj, UUID.randomUUID());

        assertEquals("crear-cita_medica", res.createWorkflowSlug());
        assertEquals("gestionar-cita_medica", res.manageWorkflowSlug());
        assertTrue(res.createdCreateWorkflow());
        assertTrue(res.createdManageWorkflow());

        ArgumentCaptor<WorkflowDefinitionDto> captor = ArgumentCaptor.forClass(WorkflowDefinitionDto.class);
        verify(workflowService, times(2)).create(captor.capture());

        WorkflowDefinitionDto createWf = captor.getAllValues().get(0);
        WorkflowDefinitionDto manageWf = captor.getAllValues().get(1);

        assertEquals(WorkflowStatus.PUBLISHED, createWf.getStatus());
        assertEquals("MICRO_APP", createWf.getCategory());
        assertTrue(createWf.getSteps().get(0).getSchemaData().contains("\"operation\":\"CREATE\""));
        assertTrue(createWf.getSettingsJson().contains("\"accessPolicy\":\"PUBLIC\""));

        assertEquals(WorkflowStatus.PUBLISHED, manageWf.getStatus());
        assertTrue(manageWf.getSteps().get(0).getSchemaData().contains("\"operation\":\"UPDATE\""));
        assertTrue(manageWf.getSettingsJson().contains("\"accessPolicy\":\"AUTHENTICATED\""));
    }
}
