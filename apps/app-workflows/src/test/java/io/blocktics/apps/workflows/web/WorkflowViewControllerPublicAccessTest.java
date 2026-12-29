package io.blocktics.apps.workflows.web;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.workflows.domain.InstanceStatus;
import io.blocktics.apps.workflows.domain.StepType;
import io.blocktics.apps.workflows.domain.WorkflowDefinition;
import io.blocktics.apps.workflows.domain.WorkflowInstance;
import io.blocktics.apps.workflows.domain.WorkflowStatus;
import io.blocktics.apps.workflows.domain.WorkflowStep;
import io.blocktics.apps.workflows.engine.ScreenFlowResolver;
import io.blocktics.apps.workflows.engine.WorkflowEngine;
import io.blocktics.apps.workflows.repository.WorkflowDefinitionRepository;
import io.blocktics.apps.workflows.repository.WorkflowInstanceRepository;
import io.blocktics.apps.workflows.repository.WorkflowStepLogRepository;
import io.blocktics.apps.workflows.repository.WorkflowStepRepository;
import io.blocktics.platform.api.ObjectDataAPI;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.PublicSiteSession;
import io.blocktics.platform.api.SiteContextProvider;
import io.blocktics.platform.api.SiteSummary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.ui.ExtendedModelMap;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

/**
 * Visitantes sin sesión en flujos {@code PUBLIC} incrustados en un sitio: la instancia sale de la sesión
 * HTTP (registrada por app-cms al renderizar la página), nunca de la URL.
 */
class WorkflowViewControllerPublicAccessTest {

    private static final String EMBED_ERROR = "workflows/public/fragments/step-content :: embedError";
    private static final String STEP = "workflows/public/fragments/step-content :: stepContent";
    private static final String COMPLETED = "workflows/public/fragments/step-content :: completedContent";

    private final UUID siteTenant = UUID.randomUUID();
    private final UUID otherTenant = UUID.randomUUID();

    private WorkflowDefinitionRepository definitionRepository;
    private WorkflowStepRepository stepRepository;
    private WorkflowInstanceRepository instanceRepository;
    private PlatformAPI platformAPI;
    private ObjectDataAPI objectDataAPI;
    private WorkflowViewController controller;
    private WorkflowDefinition def;
    private final AtomicReference<WorkflowInstance> saved = new AtomicReference<>();

    @BeforeEach
    void setUp() {
        definitionRepository = mock(WorkflowDefinitionRepository.class);
        stepRepository = mock(WorkflowStepRepository.class);
        instanceRepository = mock(WorkflowInstanceRepository.class);
        platformAPI = mock(PlatformAPI.class);
        objectDataAPI = mock(ObjectDataAPI.class);
        ObjectMapper objectMapper = new ObjectMapper();

        // Visitante anónimo: la plataforma no tiene usuario ni tenant en el contexto
        when(platformAPI.currentUser()).thenThrow(new IllegalStateException("No hay usuario autenticado en el contexto actual"));
        when(platformAPI.currentTenant()).thenThrow(new IllegalStateException("No hay usuario autenticado en el contexto actual"));

        when(instanceRepository.save(any(WorkflowInstance.class))).thenAnswer(i -> {
            saved.set(i.getArgument(0));
            return i.getArgument(0);
        });

        WorkflowEngine engine = new WorkflowEngine(definitionRepository, stepRepository, instanceRepository,
                mock(WorkflowStepLogRepository.class), new ScreenFlowResolver(objectMapper), platformAPI,
                objectMapper, objectDataAPI);
        controller = new WorkflowViewController(engine, definitionRepository, stepRepository, instanceRepository,
                platformAPI, objectMapper, objectDataAPI);

        def = publicOrderFlow(siteTenant, "{\"accessPolicy\":\"PUBLIC\","
                + "\"completionTitle\":\"¡Pedido recibido!\","
                + "\"completionMessage\":\"Gracias {{nombre}}, te escribiremos pronto.\"}");
    }

    private WorkflowDefinition publicOrderFlow(UUID tenant, String settings) {
        WorkflowDefinition d = new WorkflowDefinition(tenant, "Hacer pedido", "hacer-pedido", "Pedido");
        d.setStatus(WorkflowStatus.PUBLISHED);
        d.setSettingsJson(settings);
        String formSchema = """
            {"fields": [
              {"name": "nombre", "label": "Nombre", "type": "text", "required": true},
              {"name": "fecha", "label": "Fecha de entrega", "type": "date", "required": true, "min": "today+1"},
              {"name": "origen", "type": "hidden", "value": "web"}
            ]}
            """;
        WorkflowStep datos = new WorkflowStep(d, "datos", "Datos", StepType.SCREEN_FORM, 0, formSchema,
                "{\"onSuccess\":\"registrar\"}");
        WorkflowStep registrar = new WorkflowStep(d, "registrar", "Registrar", StepType.ACTION_LOGIC, 1,
                "{\"objectBinding\":{\"objectCode\":\"pedido\",\"operation\":\"CREATE\"}}",
                "{\"onSuccess\":\"TERMINAL\"}");
        when(definitionRepository.findBySlugAndInstanceId("hacer-pedido", tenant)).thenReturn(Optional.of(d));
        when(definitionRepository.findByIdAndInstanceId(any(), eq(tenant))).thenReturn(Optional.of(d));
        when(stepRepository.findByWorkflowIdOrderByOrderIndexAsc(any())).thenReturn(List.of(datos, registrar));
        return d;
    }

    private static MockHttpSession sessionRegisteredFor(UUID... tenants) {
        MockHttpSession session = new MockHttpSession();
        ArrayList<String> ids = new ArrayList<>();
        for (UUID t : tenants) ids.add(t.toString());
        session.setAttribute(PublicSiteSession.SESSION_PUBLIC_INSTANCE_IDS, ids);
        return session;
    }

    private String startEmbed(MockHttpSession session, String hint, UUID entryId, ExtendedModelMap model) {
        return startEmbed(session, hint, null, entryId, model);
    }

    private String startEmbed(MockHttpSession session, String hint, String site, UUID entryId, ExtendedModelMap model) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/w/hacer-pedido/embed");
        request.setSession(session);
        return controller.startEmbeddedWorkflow("hacer-pedido", entryId != null ? "pedido" : null, entryId, hint, site,
                request, session, model);
    }

    /** El gestor de sitios conoce {@code siteId} como sitio de {@code siteTenant}. */
    @SuppressWarnings("unchecked")
    private void sitesOfTenant(UUID siteId) {
        SiteContextProvider provider = mock(SiteContextProvider.class);
        when(provider.findSitesForInstance(siteTenant))
                .thenReturn(List.of(new SiteSummary(siteId, siteTenant, "Marca", "marca", null, true)));
        ObjectProvider<SiteContextProvider> objectProvider = mock(ObjectProvider.class);
        when(objectProvider.getIfAvailable()).thenReturn(provider);
        controller.setSiteContextProvider(objectProvider);
    }

    /** Inicia como anónimo desde {@code site} y envía el formulario con {@code extra}; devuelve la instancia. */
    private void startAndSubmitFrom(String site, Map<String, String> extra) {
        MockHttpSession session = sessionRegisteredFor(siteTenant);
        assertEquals(STEP, startEmbed(session, null, site, null, new ExtendedModelMap()));
        WorkflowInstance instance = saved.get();
        UUID instanceId = UUID.randomUUID();
        when(instanceRepository.findById(instanceId)).thenReturn(Optional.of(instance));
        when(instanceRepository.findByIdAndInstanceId(instanceId, siteTenant)).thenReturn(Optional.of(instance));
        when(objectDataAPI.createEntry(eq(siteTenant), any(), eq("pedido"), any())).thenReturn(Map.of("id", UUID.randomUUID()));
        Map<String, String> form = new java.util.HashMap<>(Map.of("stepKey", "datos", "nombre", "Ana",
                "fecha", LocalDate.now().plusDays(2).toString()));
        form.putAll(extra);
        MockHttpServletRequest post = new MockHttpServletRequest("POST", "/w/" + instanceId + "/step");
        post.setSession(session);
        assertEquals(COMPLETED, controller.submitStep(instanceId, form, post, new MockHttpServletResponse(), session,
                new ExtendedModelMap()));
    }

    @Test
    @DisplayName("El pedido queda en el sitio desde el que se abrió el flujo")
    void recordIsCreatedInTheSiteThatOpenedTheFlow() {
        UUID brandSite = UUID.randomUUID();
        sitesOfTenant(brandSite);

        startAndSubmitFrom(brandSite.toString(), Map.of());

        verify(objectDataAPI).createEntry(eq(siteTenant), eq(brandSite), eq("pedido"), any());
    }

    @Test
    @DisplayName("Un sitio que no es de la instancia del flujo se ignora")
    void siteOfAnotherInstanceIsIgnored() {
        sitesOfTenant(UUID.randomUUID());

        startAndSubmitFrom(UUID.randomUUID().toString(), Map.of());

        verify(objectDataAPI).createEntry(eq(siteTenant), isNull(), eq("pedido"), any());
    }

    @Test
    @DisplayName("El formulario no puede fijar claves internas como el sitio o el registro enlazado")
    void submittedInternalKeysAreIgnored() {
        UUID brandSite = UUID.randomUUID();
        UUID otherSite = UUID.randomUUID();
        String attackerEntry = UUID.randomUUID().toString();
        sitesOfTenant(brandSite);

        startAndSubmitFrom(brandSite.toString(), Map.of("_site_id", otherSite.toString(),
                "_object_pedido_id", attackerEntry));

        // El sitio es el de la página y el id enlazado es el del registro creado, no el enviado
        verify(objectDataAPI).createEntry(eq(siteTenant), eq(brandSite), eq("pedido"),
                argThat(m -> !attackerEntry.equals(m.get("_object_pedido_id"))));
    }

    @Test
    @DisplayName("Anónimo sin página de sitio registrada en la sesión: no se inicia nada (no hay 409 por tenant)")
    void anonymousWithoutRegisteredSiteGetsFriendlyError() {
        ExtendedModelMap model = new ExtendedModelMap();
        String view = startEmbed(new MockHttpSession(), siteTenant.toString(), null, model);

        assertEquals(EMBED_ERROR, view);
        assertEquals(WorkflowViewController.NO_PUBLIC_SITE_MESSAGE, model.get("errorMessage"));
        verify(definitionRepository, never()).findBySlugAndInstanceId(anyString(), any());
        verify(instanceRepository, never()).save(any());
    }

    @Test
    @DisplayName("Anónimo inicia, envía y completa un flujo PUBLIC con ACTION_LOGIC CREATE en la instancia del sitio")
    void anonymousCompletesPublicFlowWithObjectCreate() {
        MockHttpSession session = sessionRegisteredFor(siteTenant);
        ExtendedModelMap startModel = new ExtendedModelMap();

        String startView = startEmbed(session, null, UUID.randomUUID(), startModel);

        assertEquals(STEP, startView);
        WorkflowInstance instance = saved.get();
        assertEquals(siteTenant, instance.getInstanceId());
        assertEquals(session.getId(), instance.getSessionId());
        assertNull(instance.getUserId());
        // El entryId de la URL se ignora para anónimos (no se precargan registros)
        verify(objectDataAPI, never()).getEntry(any(UUID.class), anyString(), any(UUID.class));

        // date min "today+1" resuelto para el atributo HTML
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> fields = (List<Map<String, Object>>) startModel.get("fields");
        Map<String, Object> fecha = fields.stream().filter(f -> "fecha".equals(f.get("name"))).findFirst().orElseThrow();
        assertEquals(LocalDate.now().plusDays(1).toString(), fecha.get("minResolved"));

        UUID instanceId = UUID.randomUUID();
        when(instanceRepository.findById(instanceId)).thenReturn(Optional.of(instance));
        when(instanceRepository.findByIdAndInstanceId(instanceId, siteTenant)).thenReturn(Optional.of(instance));
        when(objectDataAPI.createEntry(eq(siteTenant), isNull(), eq("pedido"), any()))
                .thenReturn(Map.of("id", UUID.randomUUID()));

        MockHttpServletRequest post = new MockHttpServletRequest("POST", "/w/" + instanceId + "/step");
        post.setSession(session);
        MockHttpServletResponse response = new MockHttpServletResponse();
        ExtendedModelMap submitModel = new ExtendedModelMap();
        String submitView = controller.submitStep(instanceId,
                Map.of("stepKey", "datos", "nombre", "Ana", "fecha", LocalDate.now().plusDays(2).toString(), "origen", "web"),
                post, response, session, submitModel);

        assertEquals(COMPLETED, submitView);
        assertEquals(InstanceStatus.COMPLETED, instance.getStatus());
        verify(objectDataAPI).createEntry(eq(siteTenant), isNull(), eq("pedido"),
                argThat(m -> "Ana".equals(m.get("nombre")) && "web".equals(m.get("origen"))));
        assertEquals("¡Pedido recibido!", submitModel.get("completionTitle"));
        assertEquals("Gracias Ana, te escribiremos pronto.", submitModel.get("message"));
        assertEquals(false, submitModel.get("showFinalStatus"));
        assertEquals("object-updated", response.getHeader("HX-Trigger"));
    }

    @Test
    @DisplayName("Fecha anterior al min se rechaza en el servidor")
    void dateBelowMinIsRejectedServerSide() {
        MockHttpSession session = sessionRegisteredFor(siteTenant);
        startEmbed(session, null, null, new ExtendedModelMap());
        WorkflowInstance instance = saved.get();
        UUID instanceId = UUID.randomUUID();
        when(instanceRepository.findById(instanceId)).thenReturn(Optional.of(instance));
        when(instanceRepository.findByIdAndInstanceId(instanceId, siteTenant)).thenReturn(Optional.of(instance));

        MockHttpServletRequest post = new MockHttpServletRequest("POST", "/w/" + instanceId + "/step");
        ExtendedModelMap model = new ExtendedModelMap();
        String view = controller.submitStep(instanceId,
                Map.of("stepKey", "datos", "nombre", "Ana", "fecha", LocalDate.now().toString()),
                post, new MockHttpServletResponse(), session, model);

        assertEquals(STEP, view);
        @SuppressWarnings("unchecked")
        Map<String, String> errors = (Map<String, String>) model.get("errors");
        assertTrue(errors.containsKey("fecha"));
        verify(objectDataAPI, never()).createEntry(any(UUID.class), any(), anyString(), any());
    }

    @Test
    @DisplayName("Anónimo no puede continuar una instancia iniciada en otra sesión")
    void anonymousCannotSubmitInstanceFromAnotherSession() {
        MockHttpSession owner = sessionRegisteredFor(siteTenant);
        startEmbed(owner, null, null, new ExtendedModelMap());
        WorkflowInstance instance = saved.get();
        UUID instanceId = UUID.randomUUID();
        when(instanceRepository.findById(instanceId)).thenReturn(Optional.of(instance));

        MockHttpSession attacker = sessionRegisteredFor(siteTenant);
        assertNotEquals(owner.getId(), attacker.getId());
        MockHttpServletRequest post = new MockHttpServletRequest("POST", "/w/" + instanceId + "/step");

        assertThrows(IllegalArgumentException.class, () -> controller.submitStep(instanceId,
                Map.of("stepKey", "datos", "nombre", "Eve"), post, new MockHttpServletResponse(), attacker,
                new ExtendedModelMap()));
        verify(objectDataAPI, never()).createEntry(any(UUID.class), any(), anyString(), any());
    }

    @Test
    @DisplayName("El parámetro instance de la URL no puede apuntar a una instancia no registrada en la sesión")
    void urlHintCannotSelectUnregisteredInstance() {
        WorkflowDefinition foreign = new WorkflowDefinition(otherTenant, "Otro", "hacer-pedido", "x");
        foreign.setStatus(WorkflowStatus.PUBLISHED);
        when(definitionRepository.findBySlugAndInstanceId("hacer-pedido", otherTenant)).thenReturn(Optional.of(foreign));

        MockHttpSession session = sessionRegisteredFor(siteTenant);
        String view = startEmbed(session, otherTenant.toString(), null, new ExtendedModelMap());

        assertEquals(STEP, view);
        assertEquals(siteTenant, saved.get().getInstanceId());
        verify(definitionRepository, never()).findBySlugAndInstanceId("hacer-pedido", otherTenant);
    }

    @Test
    @DisplayName("Con varias instancias registradas, el parámetro elige entre ellas")
    void urlHintSelectsAmongRegisteredInstances() {
        publicOrderFlow(otherTenant, "{\"accessPolicy\":\"PUBLIC\"}");
        MockHttpSession session = sessionRegisteredFor(siteTenant, otherTenant);

        startEmbed(session, siteTenant.toString(), null, new ExtendedModelMap());
        assertEquals(siteTenant, saved.get().getInstanceId());

        startEmbed(session, null, null, new ExtendedModelMap());
        assertEquals(otherTenant, saved.get().getInstanceId(), "sin parámetro se usa la más reciente");
    }

    @Test
    @DisplayName("Flujos AUTHENTICATED siguen exigiendo sesión para anónimos")
    void authenticatedFlowStillRequiresLogin() {
        def.setSettingsJson("{\"accessPolicy\":\"AUTHENTICATED\"}");
        ExtendedModelMap model = new ExtendedModelMap();

        String view = startEmbed(sessionRegisteredFor(siteTenant), null, null, model);

        assertEquals(EMBED_ERROR, view);
        assertEquals("Este flujo requiere iniciar sesión para continuar.", model.get("errorMessage"));
        verify(instanceRepository, never()).save(any());
    }

    @Test
    @DisplayName("Un anónimo no puede enviar pasos de un flujo que ya no es PUBLIC")
    void anonymousSubmitRejectedWhenFlowIsNotPublic() {
        MockHttpSession session = sessionRegisteredFor(siteTenant);
        startEmbed(session, null, null, new ExtendedModelMap());
        WorkflowInstance instance = saved.get();
        UUID instanceId = UUID.randomUUID();
        when(instanceRepository.findById(instanceId)).thenReturn(Optional.of(instance));
        def.setSettingsJson("{\"accessPolicy\":\"ROLE:ADMIN\"}");

        assertThrows(IllegalStateException.class, () -> controller.submitStep(instanceId,
                Map.of("stepKey", "datos", "nombre", "Ana"), new MockHttpServletRequest(),
                new MockHttpServletResponse(), session, new ExtendedModelMap()));
    }

    @Test
    @DisplayName("Sin completionMessage: mensaje neutro y estado técnico visible solo para autenticados")
    void defaultCompletionHidesTechnicalStatusFromPublic() {
        WorkflowDefinition plain = new WorkflowDefinition(siteTenant, "x", "x", "x");
        ExtendedModelMap anon = new ExtendedModelMap();
        controller.populateCompletion(anon, plain, InstanceStatus.COMPLETED, Map.of(),
                "Flujo completado exitosamente con estado COMPLETED", false);
        assertEquals("Tus datos fueron registrados correctamente.", anon.get("message"));
        assertEquals("", anon.get("completionTitle"));
        assertEquals(false, anon.get("showFinalStatus"));

        ExtendedModelMap auth = new ExtendedModelMap();
        controller.populateCompletion(auth, plain, InstanceStatus.APPROVED, Map.of(), "Decisión registrada", true);
        assertEquals("Decisión registrada", auth.get("message"));
        assertEquals(true, auth.get("showFinalStatus"));
    }

    @Test
    @DisplayName("interpolate reemplaza {{campo}} y deja vacío lo que no existe")
    void interpolateReplacesPlaceholders() {
        assertEquals("Hola Ana ()", WorkflowViewController.interpolate("Hola {{ nombre }} ({{nope}})", Map.of("nombre", "Ana")));
        assertEquals("sin cambios", WorkflowViewController.interpolate("sin cambios", Map.of()));
        assertEquals("$1 \\", WorkflowViewController.interpolate("{{v}}", Map.of("v", "$1 \\")));
    }

    @Test
    @DisplayName("applyAllowedUrlPrefill solo precarga campos en prefillFields o prefillFromUrl y no pisa valores previos")
    void urlPrefillOnlyAllowsWhitelistedFieldsAndPreservesExistingContext() {
        WorkflowDefinition wf = new WorkflowDefinition(siteTenant, "Pedido", "pedido", "pedido");
        wf.setSettingsJson("{\"accessPolicy\":\"PUBLIC\",\"prefillFields\":[\"marca\",\"cliente_nombre\"]}");
        WorkflowStep step = new WorkflowStep();
        step.setSchemaData("{\"fields\":[{\"name\":\"producto\",\"type\":\"text\",\"prefillFromUrl\":true},{\"name\":\"estado\",\"type\":\"hidden\"}]}");

        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/w/pedido/embed");
        req.setParameter("marca", "kiosco");
        req.setParameter("producto", "Torta");
        req.setParameter("cliente_nombre", "Visitante");
        req.setParameter("estado", "aprobado");

        Map<String, Object> ctx = new java.util.HashMap<>();
        ctx.put("cliente_nombre", "Ana (precargada)");

        controller.applyAllowedUrlPrefill(wf, step, req, ctx);

        assertEquals("kiosco", ctx.get("marca"));
        assertEquals("Torta", ctx.get("producto"));
        assertEquals("Ana (precargada)", ctx.get("cliente_nombre"));
        assertFalse(ctx.containsKey("estado"));
    }
}
