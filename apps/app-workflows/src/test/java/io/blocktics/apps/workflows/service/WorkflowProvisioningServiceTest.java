package io.blocktics.apps.workflows.service;

import io.blocktics.apps.workflows.domain.StepType;
import io.blocktics.apps.workflows.domain.WorkflowStatus;
import io.blocktics.apps.workflows.dto.WorkflowDefinitionDto;
import io.blocktics.platform.api.WorkflowProvisioningAPI;
import io.blocktics.platform.api.WorkflowProvisioningAPI.StepSpec;
import io.blocktics.platform.api.WorkflowProvisioningAPI.WorkflowSpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WorkflowProvisioningServiceTest {

    @Mock private WorkflowService workflowService;

    private WorkflowProvisioningAPI service;
    private final UUID instanceId = UUID.randomUUID();
    private final UUID siteId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new WorkflowProvisioningService(workflowService);
    }

    private static WorkflowSpec hacerPedido() {
        return new WorkflowSpec("Hacer-Pedido", null, "Hacer pedido", "Pedido público", null, null,
            "{\"accessPolicy\":\"PUBLIC\",\"objectCode\":\"pedido\"}",
            List.of(
                new StepSpec("datos", "Tus datos", null, null, "{\"fields\":[]}", "{\"onSuccess\":\"crear\"}"),
                new StepSpec("crear", null, "action_logic", null,
                    "{\"setValues\":{\"estado\":\"recibido\"},\"objectBinding\":{\"objectCode\":\"pedido\",\"operation\":\"CREATE\"}}",
                    "{\"onSuccess\":\"TERMINAL\"}")));
    }

    @Test
    void createsMissingWorkflowInGivenInstancePublishedByDefault() {
        when(workflowService.existsBySlugInInstance(instanceId, "hacer-pedido")).thenReturn(false);

        assertThat(service.ensureWorkflow(instanceId, siteId, hacerPedido())).isTrue();

        ArgumentCaptor<WorkflowDefinitionDto> dto = ArgumentCaptor.forClass(WorkflowDefinitionDto.class);
        verify(workflowService).createInInstance(eq(instanceId), dto.capture());
        WorkflowDefinitionDto d = dto.getValue();
        assertThat(d.getSlug()).isEqualTo("hacer-pedido");
        assertThat(d.getCode()).isEqualTo("hacer_pedido");
        assertThat(d.getSiteId()).isEqualTo(siteId);
        assertThat(d.getStatus()).isEqualTo(WorkflowStatus.PUBLISHED);
        assertThat(d.getCategory()).isEqualTo("MICRO_APP");
        assertThat(d.getSettingsJson()).contains("\"accessPolicy\":\"PUBLIC\"");
        assertThat(d.getSteps()).hasSize(2);
        assertThat(d.getSteps().get(0).getStepType()).isEqualTo(StepType.SCREEN_FORM);
        assertThat(d.getSteps().get(0).getOrderIndex()).isZero();
        assertThat(d.getSteps().get(1).getStepType()).isEqualTo(StepType.ACTION_LOGIC);
        assertThat(d.getSteps().get(1).getOrderIndex()).isEqualTo(1);
        assertThat(d.getSteps().get(1).getTitle()).isEqualTo("crear");
        assertThat(d.getSteps().get(1).getSchemaData()).contains("setValues");
    }

    @Test
    void existingWorkflowIsNeverModified() {
        when(workflowService.existsBySlugInInstance(instanceId, "hacer-pedido")).thenReturn(true);

        assertThat(service.ensureWorkflow(instanceId, siteId, hacerPedido())).isFalse();
        verify(workflowService, never()).createInInstance(any(), any());
    }

    @Test
    void rejectsInvalidSlugStepTypeJsonAndDuplicateKeys() {
        assertThatThrownBy(() -> service.ensureWorkflow(instanceId, siteId,
            new WorkflowSpec("../admin", null, null, null, null, null, null, List.of(new StepSpec("a", null, null, null, null, null)))))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("slug");
        assertThatThrownBy(() -> service.ensureWorkflow(instanceId, siteId,
            new WorkflowSpec("f", null, null, null, null, null, null, List.of(new StepSpec("a", null, "TELEPORT", null, null, null)))))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("stepType");
        assertThatThrownBy(() -> service.ensureWorkflow(instanceId, siteId,
            new WorkflowSpec("f", null, null, null, null, null, "[1,2]", List.of(new StepSpec("a", null, null, null, null, null)))))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("settingsJson");
        assertThatThrownBy(() -> service.ensureWorkflow(instanceId, siteId,
            new WorkflowSpec("f", null, null, null, null, null, null,
                List.of(new StepSpec("a", null, null, null, null, null), new StepSpec("a", null, null, null, null, null)))))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("duplicado");
        assertThatThrownBy(() -> service.ensureWorkflow(instanceId, siteId,
            new WorkflowSpec("f", null, null, null, null, null, null, List.of())))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("al menos un paso");
        verify(workflowService, never()).createInInstance(any(), any());
    }
}
