package io.blocktics.apps.workflows.web;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.workflows.domain.WorkflowDefinition;
import io.blocktics.apps.workflows.domain.WorkflowInstance;
import io.blocktics.apps.workflows.domain.WorkflowStep;
import io.blocktics.apps.workflows.dto.StepExecutionResult;
import io.blocktics.apps.workflows.dto.StepSubmissionRequest;
import io.blocktics.apps.workflows.domain.InstanceStatus;
import io.blocktics.apps.workflows.engine.FieldDateBounds;
import io.blocktics.apps.workflows.engine.WorkflowEngine;
import io.blocktics.apps.workflows.repository.WorkflowDefinitionRepository;
import io.blocktics.apps.workflows.repository.WorkflowInstanceRepository;
import io.blocktics.apps.workflows.repository.WorkflowStepRepository;
import io.blocktics.platform.api.ObjectDataAPI;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.PublicSiteSession;
import io.blocktics.platform.api.SiteContextProvider;
import io.blocktics.platform.api.SiteSummary;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Controller
@RequestMapping("/w")
public class WorkflowViewController {

    private static final Logger log = LoggerFactory.getLogger(WorkflowViewController.class);
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_]{1,64})\\s*}}");
    private static final Pattern SAFE_FIELD_NAME = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");
    private static final int MAX_PREFILL_VALUE_LENGTH = 2000;
    static final String NO_PUBLIC_SITE_MESSAGE =
            "Abre este formulario desde la página del sitio donde está publicado.";

    private final WorkflowEngine workflowEngine;
    private final WorkflowDefinitionRepository definitionRepository;
    private final WorkflowStepRepository stepRepository;
    private final WorkflowInstanceRepository instanceRepository;
    private final PlatformAPI platformAPI;
    private final ObjectMapper objectMapper;
    private final ObjectDataAPI objectDataAPI;

    public WorkflowViewController(WorkflowEngine workflowEngine,
                                  WorkflowDefinitionRepository definitionRepository,
                                  WorkflowStepRepository stepRepository,
                                  WorkflowInstanceRepository instanceRepository,
                                  PlatformAPI platformAPI,
                                  ObjectMapper objectMapper) {
        this(workflowEngine, definitionRepository, stepRepository, instanceRepository, platformAPI, objectMapper, (ObjectDataAPI) null);
    }

    @Autowired
    public WorkflowViewController(WorkflowEngine workflowEngine,
                                  WorkflowDefinitionRepository definitionRepository,
                                  WorkflowStepRepository stepRepository,
                                  WorkflowInstanceRepository instanceRepository,
                                  PlatformAPI platformAPI,
                                  ObjectMapper objectMapper,
                                  ObjectProvider<ObjectDataAPI> objectDataAPIProvider) {
        this(workflowEngine, definitionRepository, stepRepository, instanceRepository, platformAPI, objectMapper,
                objectDataAPIProvider != null ? objectDataAPIProvider.getIfAvailable() : null);
    }

    public WorkflowViewController(WorkflowEngine workflowEngine,
                                  WorkflowDefinitionRepository definitionRepository,
                                  WorkflowStepRepository stepRepository,
                                  WorkflowInstanceRepository instanceRepository,
                                  PlatformAPI platformAPI,
                                  ObjectMapper objectMapper,
                                  ObjectDataAPI objectDataAPI) {
        this.workflowEngine = workflowEngine;
        this.definitionRepository = definitionRepository;
        this.stepRepository = stepRepository;
        this.instanceRepository = instanceRepository;
        this.platformAPI = platformAPI;
        this.objectMapper = objectMapper;
        this.objectDataAPI = objectDataAPI;
    }

    private ObjectProvider<SiteContextProvider> siteContextProvider;

    @Autowired(required = false)
    void setSiteContextProvider(ObjectProvider<SiteContextProvider> siteContextProvider) {
        this.siteContextProvider = siteContextProvider;
    }

    /**
     * Sitio desde el que se abrió el flujo ({@link PublicSiteSession#SITE_PARAM}), solo si pertenece a la
     * instancia del flujo; si no, {@code null} (el registro queda sin sitio).
     */
    UUID resolveSite(String siteHint, UUID tenantId) {
        if (siteHint == null || siteHint.isBlank() || tenantId == null) {
            return null;
        }
        UUID requested;
        try {
            requested = UUID.fromString(siteHint.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
        SiteContextProvider provider = siteContextProvider != null ? siteContextProvider.getIfAvailable() : null;
        if (provider == null) {
            return null;
        }
        return provider.findSitesForInstance(tenantId).stream()
                .filter(site -> !site.isGlobal() && requested.equals(site.id()))
                .map(SiteSummary::id)
                .findFirst()
                .orElse(null);
    }

    /** Instancia del usuario autenticado, o {@code null} si es un visitante sin sesión. */
    private UUID authenticatedTenantId() {
        try {
            return platformAPI.currentTenant().instanceId();
        } catch (Exception e) {
            return null;
        }
    }

    private UUID authenticatedUserId() {
        try {
            var user = platformAPI.currentUser();
            return user != null ? user.id() : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Instancia para un visitante anónimo: solo una de las que {@code app-cms} registró en su sesión al
     * mostrarle una página pública con un flujo incrustado ({@link PublicSiteSession}). El parámetro
     * {@code hint} solo elige entre esas; nunca agrega una instancia nueva.
     */
    static UUID resolvePublicTenantId(HttpSession session, String hint) {
        if (session == null) {
            return null;
        }
        Object raw = session.getAttribute(PublicSiteSession.SESSION_PUBLIC_INSTANCE_IDS);
        if (!(raw instanceof List<?> remembered) || remembered.isEmpty()) {
            return null;
        }
        List<UUID> allowed = new ArrayList<>();
        for (Object o : remembered) {
            try {
                allowed.add(UUID.fromString(String.valueOf(o).trim()));
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (allowed.isEmpty()) {
            return null;
        }
        if (hint != null && !hint.isBlank()) {
            for (UUID id : allowed) {
                if (id.toString().equalsIgnoreCase(hint.trim())) {
                    return id;
                }
            }
        }
        return allowed.get(allowed.size() - 1);
    }

    @GetMapping("/{slug}")
    public String startWorkflow(@PathVariable String slug,
                                @RequestParam(required = false) String objectCode,
                                @RequestParam(required = false) UUID entryId,
                                @RequestParam(name = PublicSiteSession.INSTANCE_HINT_PARAM, required = false) String instanceHint,
                                @RequestParam(name = PublicSiteSession.SITE_PARAM, required = false) String siteHint,
                                HttpServletRequest request,
                                HttpSession session,
                                Model model) {
        return renderStartWorkflow(slug, objectCode, entryId, instanceHint, siteHint, request, session, model, false);
    }

    /**
     * Endpoint de montaje inline vía HTMX para incrustar flujos en páginas CMS o modales de Micro-App
     * sin necesidad de {@code <iframe>} (ADR-0055).
     */
    @GetMapping("/{slug}/embed")
    public String startEmbeddedWorkflow(@PathVariable String slug,
                                        @RequestParam(required = false) String objectCode,
                                        @RequestParam(required = false) UUID entryId,
                                        @RequestParam(name = PublicSiteSession.INSTANCE_HINT_PARAM, required = false) String instanceHint,
                                        @RequestParam(name = PublicSiteSession.SITE_PARAM, required = false) String siteHint,
                                        HttpServletRequest request,
                                        HttpSession session,
                                        Model model) {
        return renderStartWorkflow(slug, objectCode, entryId, instanceHint, siteHint, request, session, model, true);
    }

    private String renderStartWorkflow(String slug,
                                       String objectCode,
                                       UUID entryId,
                                       String instanceHint,
                                       String siteHint,
                                       HttpServletRequest request,
                                       HttpSession session,
                                       Model model,
                                       boolean embedded) {
        UUID userId = authenticatedUserId();
        UUID tenantId = userId != null ? authenticatedTenantId() : null;
        boolean anonymous = tenantId == null;
        if (anonymous) {
            tenantId = resolvePublicTenantId(session, instanceHint);
        }
        if (tenantId == null) {
            model.addAttribute("errorMessage", NO_PUBLIC_SITE_MESSAGE);
            return embedded ? "workflows/public/fragments/step-content :: embedError" : "workflows/public/not-found";
        }

        WorkflowDefinition def = definitionRepository.findBySlugAndInstanceId(slug, tenantId)
                .orElse(null);

        if (def == null) {
            model.addAttribute("errorMessage", "El flujo de trabajo solicitado no existe.");
            return embedded ? "workflows/public/fragments/step-content :: embedError" : "workflows/public/not-found";
        }

        String clientIp = request.getRemoteAddr();
        String sessionId = session.getId();

        try {
            // Un visitante anónimo no puede precargar registros por entryId (leería datos ajenos)
            WorkflowInstance instance = workflowEngine.startBySlugInTenant(tenantId, slug, userId, sessionId, clientIp,
                    anonymous ? null : objectCode, anonymous ? null : entryId, resolveSite(siteHint, tenantId));
            List<WorkflowStep> steps = stepRepository.findByWorkflowIdOrderByOrderIndexAsc(def.getId());
            Map<String, Object> initialContext = workflowEngine.parseContextData(instance.getContextData());

            model.addAttribute("workflow", def);
            model.addAttribute("instance", instance);

            if (instance.getStatus() != InstanceStatus.IN_PROGRESS && instance.getStatus() != InstanceStatus.AMENDMENT) {
                // El flujo terminó o quedó en aprobación con pasos automáticos al iniciar
                if (instance.getStatus() == InstanceStatus.PENDING_REVIEW) {
                    model.addAttribute("message", "Tu solicitud fue enviada y está pendiente de aprobación.");
                    return "workflows/public/fragments/step-content :: pendingReviewContent";
                }
                populateCompletion(model, def, instance.getStatus(), initialContext, null, !anonymous);
                return "workflows/public/fragments/step-content :: completedContent";
            }

            WorkflowStep currentStep = steps.stream()
                    .filter(s -> s.getStepKey().equals(instance.getCurrentStepKey()))
                    .findFirst()
                    .orElse(steps.get(0));
            applyAllowedUrlPrefill(def, currentStep, request, initialContext);
            populateStepModel(model, currentStep, initialContext, Map.of(), steps, tenantId);

            return embedded ? "workflows/public/fragments/step-content :: stepContent" : "workflows/public/view";
        } catch (Exception e) {
            log.error("Failed to start workflow {}: {}", slug, e.getMessage());
            model.addAttribute("errorMessage", e.getMessage());
            return embedded ? "workflows/public/fragments/step-content :: embedError" : "workflows/public/not-found";
        }
    }

    @PostMapping("/{instanceId}/step")
    public String submitStep(@PathVariable UUID instanceId,
                             @RequestParam Map<String, String> formParams,
                             HttpServletRequest request,
                             HttpServletResponse response,
                             HttpSession session,
                             Model model) {
        UUID authTenant = authenticatedUserId() != null ? authenticatedTenantId() : null;
        boolean anonymous = authTenant == null;

        WorkflowInstance instance;
        if (!anonymous) {
            instance = instanceRepository.findByIdAndInstanceId(instanceId, authTenant)
                    .orElseThrow(() -> new IllegalArgumentException("Instancia no encontrada"));
        } else {
            // Visitante sin sesión: solo puede continuar un flujo iniciado en su misma sesión HTTP
            String sessionId = session != null ? session.getId() : null;
            instance = instanceRepository.findById(instanceId)
                    .filter(i -> sessionId != null && sessionId.equals(i.getSessionId()))
                    .orElseThrow(() -> new IllegalArgumentException("Instancia no encontrada"));
        }
        UUID tenantId = instance.getInstanceId();
        UUID workflowId = instance.getWorkflow().getId();
        WorkflowDefinition def = definitionRepository.findByIdAndInstanceId(workflowId, tenantId)
                .orElseThrow(() -> new IllegalArgumentException("Flujo no encontrado"));
        if (anonymous && !workflowEngine.isPublicWorkflow(def)) {
            throw new IllegalStateException("Este flujo requiere iniciar sesión para continuar.");
        }

        String stepKey = formParams.get("stepKey");
        String action = formParams.getOrDefault("action", "next");

        Map<String, Object> data = new HashMap<>();
        for (Map.Entry<String, String> entry : formParams.entrySet()) {
            String k = entry.getKey();
            if (!k.equals("stepKey") && !k.equals("action") && !k.equals("_csrf")) {
                data.put(k, entry.getValue());
            }
        }

        // Ensure unchecked boolean checkboxes in the current step explicitly submit false
        List<WorkflowStep> steps = stepRepository.findByWorkflowIdOrderByOrderIndexAsc(workflowId);
        steps.stream()
                .filter(s -> s.getStepKey().equals(stepKey))
                .findFirst()
                .ifPresent(s -> {
                    for (Map<String, Object> f : parseFields(s.getSchemaData(), null)) {
                        String type = f.get("type") != null ? f.get("type").toString() : "text";
                        String mode = f.get("mode") != null ? f.get("mode").toString() : "capture";
                        Object nameObj = f.get("name");
                        if ("boolean".equalsIgnoreCase(type) && !"show".equalsIgnoreCase(mode) && nameObj != null) {
                            data.putIfAbsent(nameObj.toString(), false);
                        }
                    }
                });

        StepSubmissionRequest submissionRequest = new StepSubmissionRequest(data, action);
        StepExecutionResult result = workflowEngine.submitStepInTenant(tenantId, instanceId, stepKey, submissionRequest, request.getRemoteAddr());

        // Reload after engine call to avoid LazyInitializationException on instance.getWorkflow()
        instance = instanceRepository.findByIdAndInstanceId(instanceId, tenantId)
                .orElseThrow(() -> new IllegalArgumentException("Instancia no encontrada"));

        if (result.hasErrors()) {
            WorkflowStep step = steps.stream()
                    .filter(s -> s.getStepKey().equals(stepKey))
                    .findFirst()
                    .orElse(null);

            Map<String, Object> mergedContext = workflowEngine.parseContextData(instance.getContextData());
            mergedContext.putAll(data);
            model.addAttribute("workflow", def);
            model.addAttribute("instance", instance);
            populateStepModel(model, step, mergedContext, result.getFieldErrors(), steps, tenantId);
            return "workflows/public/fragments/step-content :: stepContent";
        }

        if (result.isTerminal()) {
            // Notifica vía HTMX a cualquier vista de Objeto Dinámico en la página (object-list / object-detail)
            response.setHeader("HX-Trigger", "object-updated");
            model.addAttribute("workflow", def);
            model.addAttribute("instance", instance);
            populateCompletion(model, def, result.getStatus(),
                    workflowEngine.parseContextData(instance.getContextData()), result.getMessage(), !anonymous);
            return "workflows/public/fragments/step-content :: completedContent";
        }

        if (result.getStatus() == InstanceStatus.PENDING_REVIEW) {
            response.setHeader("HX-Trigger", "object-updated");
            model.addAttribute("workflow", def);
            model.addAttribute("instance", instance);
            model.addAttribute("message", result.getMessage());
            return "workflows/public/fragments/step-content :: pendingReviewContent";
        }

        // Advance to next step
        WorkflowStep nextStep = steps.stream()
                .filter(s -> s.getStepKey().equals(result.getNextStepKey()))
                .findFirst()
                .orElse(null);

        Map<String, Object> accumulatedContext = workflowEngine.parseContextData(instance.getContextData());

        model.addAttribute("workflow", def);
        model.addAttribute("instance", instance);
        populateStepModel(model, nextStep, accumulatedContext, Map.of(), steps, tenantId);

        return "workflows/public/fragments/step-content :: stepContent";
    }

    /**
     * Pantalla final. Con {@code completionTitle} / {@code completionMessage} en {@code settingsJson} se
     * personaliza (admite {@code {{campo}}} con valores del flujo). El estado técnico (COMPLETED, ...)
     * solo se muestra a usuarios autenticados.
     */
    void populateCompletion(Model model,
                            WorkflowDefinition def,
                            InstanceStatus status,
                            Map<String, Object> context,
                            String engineMessage,
                            boolean showStatus) {
        JsonNode settings = readSettings(def);
        String title = settings.path("completionTitle").asString("").trim();
        String message = settings.path("completionMessage").asString("").trim();
        if (message.isEmpty()) {
            message = (status == null || status == InstanceStatus.COMPLETED || engineMessage == null || engineMessage.isBlank())
                    ? "Tus datos fueron registrados correctamente."
                    : engineMessage;
        }
        model.addAttribute("completionTitle", interpolate(title, context));
        model.addAttribute("message", interpolate(message, context));
        model.addAttribute("finalStatus", status);
        model.addAttribute("showFinalStatus", showStatus);
    }

    static String interpolate(String template, Map<String, Object> context) {
        if (template == null || template.isEmpty() || template.indexOf("{{") < 0) {
            return template;
        }
        Matcher m = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            Object v = context != null ? context.get(m.group(1)) : null;
            m.appendReplacement(out, Matcher.quoteReplacement(v != null ? v.toString() : ""));
        }
        m.appendTail(out);
        return out.toString();
    }

    private JsonNode readSettings(WorkflowDefinition def) {
        if (def == null || def.getSettingsJson() == null || def.getSettingsJson().isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            JsonNode node = objectMapper.readTree(def.getSettingsJson());
            return node != null ? node : objectMapper.createObjectNode();
        } catch (Exception e) {
            return objectMapper.createObjectNode();
        }
    }

    @org.springframework.web.bind.annotation.ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public org.springframework.http.ResponseEntity<String> handleRejectedSubmission(RuntimeException ex) {
        log.warn("Workflow submission rejected: {}", ex.getMessage());
        String safe = org.springframework.web.util.HtmlUtils.htmlEscape(ex.getMessage() != null ? ex.getMessage() : "Solicitud inválida");
        String html = "<div class=\"p-4 rounded-lg bg-red-50 border border-red-200 text-sm text-red-700\" role=\"alert\">"
                + safe + "</div>";
        return org.springframework.http.ResponseEntity.status(org.springframework.http.HttpStatus.CONFLICT)
                .contentType(org.springframework.http.MediaType.TEXT_HTML)
                .body(html);
    }

    private void populateStepModel(Model model,
                                   WorkflowStep step,
                                   Map<String, Object> contextData,
                                   Map<String, String> errors,
                                   List<WorkflowStep> steps,
                                   UUID tenantId) {
        String schemaJson = step != null ? step.getSchemaData() : "{}";
        model.addAttribute("currentStep", step);
        model.addAttribute("fields", parseFields(schemaJson, tenantId));
        model.addAttribute("stepSubtitle", parseSchemaText(schemaJson, "subtitle"));
        model.addAttribute("stepMessage", parseSchemaText(schemaJson, "message"));
        model.addAttribute("stepButtonLabel", parseSchemaText(schemaJson, "buttonLabel"));
        model.addAttribute("contextData", contextData != null ? contextData : Map.of());
        model.addAttribute("errors", errors != null ? errors : Map.of());
        model.addAttribute("totalSteps", steps.size());
        model.addAttribute("currentStepIndex", step != null ? steps.indexOf(step) + 1 : 1);
    }

    private String parseSchemaText(String schemaJson, String key) {
        if (schemaJson == null || schemaJson.isBlank()) return "";
        try {
            JsonNode root = objectMapper.readTree(schemaJson);
            return root.path(key).asString("").trim();
        } catch (Exception e) {
            return "";
        }
    }

    private List<Map<String, Object>> parseFields(String schemaJson, UUID tenantId) {
        if (schemaJson == null || schemaJson.isBlank()) return List.of();
        try {
            JsonNode root = objectMapper.readTree(schemaJson);
            JsonNode fieldsNode = root.get("fields");
            if (fieldsNode != null && fieldsNode.isArray()) {
                List<Map<String, Object>> rawFields = objectMapper.convertValue(fieldsNode, new TypeReference<List<Map<String, Object>>>() {});
                for (Map<String, Object> field : rawFields) {
                    String fType = field.get("type") != null ? field.get("type").toString().trim().toLowerCase() : "";
                    if ("date".equals(fType)) {
                        // min/max admiten "today", "today+N" o fecha ISO: se resuelven para el atributo HTML
                        field.put("minResolved", FieldDateBounds.resolveIso(field.get("min") != null ? field.get("min").toString() : null));
                        field.put("maxResolved", FieldDateBounds.resolveIso(field.get("max") != null ? field.get("max").toString() : null));
                    }
                    String sourceObjectCode = field.get("sourceObjectCode") != null ? field.get("sourceObjectCode").toString().trim() : "";
                    if (("object-ref".equals(fType) || !sourceObjectCode.isEmpty()) && !sourceObjectCode.isEmpty() && objectDataAPI != null) {
                        field.put("options", loadObjectRefOptions(tenantId, sourceObjectCode,
                                field.get("labelField") != null ? field.get("labelField").toString().trim() : ""));
                        continue;
                    }
                    Object opts = field.get("options");
                    if (opts instanceof List<?> optList) {
                        List<Map<String, String>> normalized = new ArrayList<>();
                        for (Object o : optList) {
                            if (o instanceof Map<?, ?> m) {
                                String v = m.get("value") != null ? m.get("value").toString() : "";
                                String l = m.get("label") != null ? m.get("label").toString() : v;
                                normalized.add(Map.of("value", v, "label", l));
                            } else if (o != null) {
                                String s = o.toString();
                                normalized.add(Map.of("value", s, "label", s));
                            }
                        }
                        field.put("options", normalized);
                    }
                }
                return rawFields;
            }
        } catch (Exception e) {
            log.warn("Could not parse schema fields: {}", e.getMessage());
        }
        return List.of();
    }

    private List<Map<String, String>> loadObjectRefOptions(UUID tenantId, String sourceObjectCode, String preferredLabelField) {
        List<Map<String, String>> options = new ArrayList<>();
        try {
            var objOpt = objectDataAPI.findPublishedObject(tenantId, sourceObjectCode);
            if (objOpt.isEmpty()) return options;
            String labelField = preferredLabelField;
            if (labelField == null || labelField.isBlank()) {
                labelField = objOpt.get().fields().stream()
                        .filter(f -> f.get("name") != null)
                        .filter(f -> {
                            String t = f.get("type") != null ? f.get("type").toString() : "text";
                            return !"image".equals(t) && !"file".equals(t) && !"boolean".equals(t) && !"repeatable".equals(t);
                        })
                        .map(f -> f.get("name").toString())
                        .findFirst()
                        .orElse("id");
            }
            List<Map<String, Object>> entries = objectDataAPI.listEntries(tenantId, sourceObjectCode);
            for (Map<String, Object> row : entries) {
                Object id = row.get("id");
                if (id == null) continue;
                Object lbl = row.get(labelField);
                String labelStr = (lbl != null && !lbl.toString().isBlank()) ? lbl.toString() : id.toString();
                options.add(Map.of("value", id.toString(), "label", labelStr));
            }
        } catch (Exception e) {
            log.warn("No se pudieron cargar opciones relacionales del objeto '{}': {}", sourceObjectCode, e.getMessage());
        }
        return options;
    }

    /**
     * Precarga en {@code initialContext} únicamente los campos explícitamente autorizados por el flujo:
     * <ul>
     *   <li>Lista {@code prefillFields} en {@code workflow.settingsJson} (p. ej. {@code ["marca","producto"]}).</li>
     *   <li>Campos del paso actual marcados con {@code "prefillFromUrl": true} en {@code schemaData.fields[]}.</li>
     * </ul>
     * Nunca sobreescribe valores ya presentes en el contexto (p. ej. precargados por {@code entryId}).
     */
    void applyAllowedUrlPrefill(WorkflowDefinition def,
                                WorkflowStep step,
                                HttpServletRequest request,
                                Map<String, Object> initialContext) {
        if (request == null || initialContext == null) {
            return;
        }
        Set<String> allowed = new LinkedHashSet<>();
        if (def != null && def.getSettingsJson() != null && !def.getSettingsJson().isBlank()) {
            try {
                JsonNode settings = objectMapper.readTree(def.getSettingsJson());
                JsonNode prefillNode = settings.get("prefillFields");
                if (prefillNode != null && prefillNode.isArray()) {
                    for (JsonNode n : prefillNode) {
                        if (n != null && n.isString()) {
                            String name = n.asString("").trim();
                            if (SAFE_FIELD_NAME.matcher(name).matches()) {
                                allowed.add(name);
                            }
                        }
                    }
                }
            } catch (Exception e) {
                log.debug("Could not parse prefillFields from workflow settingsJson: {}", e.getMessage());
            }
        }
        if (step != null && step.getSchemaData() != null && !step.getSchemaData().isBlank()) {
            try {
                JsonNode schema = objectMapper.readTree(step.getSchemaData());
                JsonNode fields = schema.get("fields");
                if (fields != null && fields.isArray()) {
                    for (JsonNode f : fields) {
                        if (f != null && f.path("prefillFromUrl").asBoolean(false)) {
                            String name = f.path("name").asString("").trim();
                            if (SAFE_FIELD_NAME.matcher(name).matches()) {
                                allowed.add(name);
                            }
                        }
                    }
                }
            } catch (Exception e) {
                log.debug("Could not parse prefillFromUrl from step schemaData: {}", e.getMessage());
            }
        }
        for (String fieldName : allowed) {
            if (initialContext.containsKey(fieldName)) {
                Object existing = initialContext.get(fieldName);
                if (existing != null && !existing.toString().isBlank()) {
                    continue;
                }
            }
            String paramVal = request.getParameter(fieldName);
            if (paramVal != null) {
                String trimmed = paramVal.trim();
                if (!trimmed.isEmpty() && trimmed.length() <= MAX_PREFILL_VALUE_LENGTH) {
                    initialContext.put(fieldName, trimmed);
                }
            }
        }
    }
}
