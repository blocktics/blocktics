package io.blocktics.apps.workflows.engine;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.workflows.domain.StepType;
import io.blocktics.apps.workflows.domain.WorkflowDefinition;
import io.blocktics.apps.workflows.domain.WorkflowInstance;
import io.blocktics.apps.workflows.domain.WorkflowStatus;
import io.blocktics.apps.workflows.domain.WorkflowStep;
import io.blocktics.apps.workflows.repository.WorkflowDefinitionRepository;
import io.blocktics.apps.workflows.repository.WorkflowInstanceRepository;
import io.blocktics.apps.workflows.repository.WorkflowStepLogRepository;
import io.blocktics.apps.workflows.repository.WorkflowStepRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.TenantContext;
import io.blocktics.platform.security.AccessService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** ADR-0057: {@code accessPolicy = PERMISSION} y {@code PERMISSION:<nombre>}, mirados en el sitio del flujo. */
class WorkflowEnginePermissionPolicyTest {

    private final UUID tenantId = UUID.randomUUID();
    private final UUID siteA = UUID.randomUUID();
    private final UUID siteB = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();
    private WorkflowDefinitionRepository definitionRepository;
    private WorkflowStepRepository stepRepository;
    private WorkflowInstanceRepository instanceRepository;
    private AccessService access;
    private WorkflowEngine engine;

    @BeforeEach
    void setUp() {
        definitionRepository = mock(WorkflowDefinitionRepository.class);
        stepRepository = mock(WorkflowStepRepository.class);
        instanceRepository = mock(WorkflowInstanceRepository.class);
        PlatformAPI platformAPI = mock(PlatformAPI.class);
        when(platformAPI.currentTenant()).thenReturn(new TenantContext(tenantId, "t.blocktics.io", null));
        ObjectMapper mapper = new ObjectMapper();
        engine = new WorkflowEngine(definitionRepository, stepRepository, instanceRepository,
            mock(WorkflowStepLogRepository.class), new ScreenFlowResolver(mapper), platformAPI, mapper);
        access = mock(AccessService.class);
        engine.setAccess(access);
        when(instanceRepository.save(any(WorkflowInstance.class))).thenAnswer(i -> i.getArgument(0));
    }

    private void flow(String slug, String policy) {
        WorkflowDefinition def = new WorkflowDefinition(tenantId, "Gestionar pedido", slug, "");
        def.setStatus(WorkflowStatus.PUBLISHED);
        def.setSettingsJson("{\"accessPolicy\":\"" + policy + "\"}");
        when(definitionRepository.findBySlugAndInstanceId(slug, tenantId)).thenReturn(Optional.of(def));
        when(stepRepository.findByWorkflowIdOrderByOrderIndexAsc(def.getId()))
            .thenReturn(List.of(new WorkflowStep(def, "s1", "Paso", StepType.SCREEN_FORM, 0, "{}", "{}")));
    }

    private WorkflowInstance start(String slug, UUID user, UUID site) {
        return engine.startBySlugInTenant(tenantId, slug, user, "sess", "127.0.0.1", null, null, site);
    }

    @Test
    void ownPermissionIsCheckedInTheFlowSite() {
        flow("gestionar-pedido", "PERMISSION");
        when(access.can("workflows:gestionar-pedido:run", siteA)).thenReturn(true);

        assertNotNull(start("gestionar-pedido", userId, siteA));
        assertThrows(IllegalStateException.class, () -> start("gestionar-pedido", userId, siteB));
    }

    @Test
    void namedPermissionIsChecked() {
        flow("cambiar-estado", "PERMISSION:objects:pedido:update");
        when(access.can("objects:pedido:update", siteA)).thenReturn(true);

        assertNotNull(start("cambiar-estado", userId, siteA));
        assertThrows(IllegalStateException.class, () -> start("cambiar-estado", userId, siteB));
    }

    @Test
    void editingARecordOfAnotherSiteIsRefused() {
        io.blocktics.platform.api.ObjectDataAPI objects = mock(io.blocktics.platform.api.ObjectDataAPI.class);
        PlatformAPI platformAPI = mock(PlatformAPI.class);
        when(platformAPI.currentTenant()).thenReturn(new TenantContext(tenantId, "t.blocktics.io", null));
        ObjectMapper mapper = new ObjectMapper();
        engine = new WorkflowEngine(definitionRepository, stepRepository, instanceRepository,
            mock(WorkflowStepLogRepository.class), new ScreenFlowResolver(mapper), platformAPI, mapper, objects);
        engine.setAccess(access);
        flow("gestionar-pedido", "PERMISSION:objects:pedido:update");
        when(access.can("objects:pedido:update", siteA)).thenReturn(true);
        UUID ofSiteB = UUID.randomUUID();
        UUID ofSiteA = UUID.randomUUID();
        when(objects.getEntry(tenantId, "pedido", ofSiteB)).thenReturn(Optional.of(java.util.Map.of("site_id", siteB)));
        when(objects.getEntry(tenantId, "pedido", ofSiteA)).thenReturn(Optional.of(java.util.Map.of("site_id", siteA)));

        assertThrows(IllegalStateException.class, () ->
            engine.startBySlugInTenant(tenantId, "gestionar-pedido", userId, "s", "127.0.0.1", "pedido", ofSiteB, siteA));
        assertNotNull(engine.startBySlugInTenant(tenantId, "gestionar-pedido", userId, "s", "127.0.0.1", "pedido", ofSiteA, siteA));
        // El flujo puede estar definido en otro sitio (el portal) y abrirse sin sitio: manda el del registro.
        assertNotNull(engine.startBySlugInTenant(tenantId, "gestionar-pedido", userId, "s", "127.0.0.1", "pedido", ofSiteA, null));
        assertThrows(IllegalStateException.class, () ->
            engine.startBySlugInTenant(tenantId, "gestionar-pedido", userId, "s", "127.0.0.1", "pedido", ofSiteB, null));
    }

    @Test
    void permissionPolicyNeedsASession() {
        flow("gestionar-pedido", "PERMISSION");
        assertThrows(IllegalStateException.class, () -> start("gestionar-pedido", null, siteA));
    }
}
