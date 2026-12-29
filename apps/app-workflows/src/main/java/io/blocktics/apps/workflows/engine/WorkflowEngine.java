package io.blocktics.apps.workflows.engine;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.workflows.domain.InstanceStatus;
import io.blocktics.apps.workflows.domain.WorkflowDefinition;
import io.blocktics.apps.workflows.domain.WorkflowInstance;
import io.blocktics.apps.workflows.domain.WorkflowStatus;
import io.blocktics.apps.workflows.domain.WorkflowStep;
import io.blocktics.apps.workflows.domain.WorkflowStepLog;
import io.blocktics.apps.workflows.dto.StepExecutionResult;
import io.blocktics.apps.workflows.dto.StepSubmissionRequest;
import io.blocktics.apps.workflows.event.WorkflowCompletedEvent;
import io.blocktics.apps.workflows.event.WorkflowStartedEvent;
import io.blocktics.apps.workflows.repository.WorkflowDefinitionRepository;
import io.blocktics.apps.workflows.repository.WorkflowInstanceRepository;
import io.blocktics.apps.workflows.repository.WorkflowStepLogRepository;
import io.blocktics.apps.workflows.repository.WorkflowStepRepository;
import io.blocktics.platform.api.ObjectDataAPI;
import io.blocktics.platform.security.AccessService;
import io.blocktics.platform.security.PermissionNames;
import io.blocktics.platform.api.PlatformAPI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
@Transactional
public class WorkflowEngine {

    private static final Logger log = LoggerFactory.getLogger(WorkflowEngine.class);
    private static final int MAX_AUTO_STEPS = 10;
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[\\w-\\.]+@([\\w-]+\\.)+[\\w-]{2,4}$");
    private static final java.util.Set<String> OBJECT_SYSTEM_COLUMNS = java.util.Set.of(
        "id", "instance_id", "site_id", "status", "created_at", "updated_at", "created_by", "updated_by", "version"
    );

    private final WorkflowDefinitionRepository definitionRepository;
    private final WorkflowStepRepository stepRepository;
    private final WorkflowInstanceRepository instanceRepository;
    private final WorkflowStepLogRepository stepLogRepository;
    private final ScreenFlowResolver screenFlowResolver;
    private final PlatformAPI platformAPI;
    private final ObjectMapper objectMapper;
    private final ObjectDataAPI objectDataAPI;

    public WorkflowEngine(WorkflowDefinitionRepository definitionRepository,
                          WorkflowStepRepository stepRepository,
                          WorkflowInstanceRepository instanceRepository,
                          WorkflowStepLogRepository stepLogRepository,
                          ScreenFlowResolver screenFlowResolver,
                          PlatformAPI platformAPI,
                          ObjectMapper objectMapper) {
        this(definitionRepository, stepRepository, instanceRepository, stepLogRepository,
             screenFlowResolver, platformAPI, objectMapper, (ObjectDataAPI) null);
    }

    @Autowired
    public WorkflowEngine(WorkflowDefinitionRepository definitionRepository,
                          WorkflowStepRepository stepRepository,
                          WorkflowInstanceRepository instanceRepository,
                          WorkflowStepLogRepository stepLogRepository,
                          ScreenFlowResolver screenFlowResolver,
                          PlatformAPI platformAPI,
                          ObjectMapper objectMapper,
                          ObjectProvider<ObjectDataAPI> objectDataAPIProvider) {
        this(definitionRepository, stepRepository, instanceRepository, stepLogRepository,
             screenFlowResolver, platformAPI, objectMapper,
             objectDataAPIProvider != null ? objectDataAPIProvider.getIfAvailable() : null);
    }

    public WorkflowEngine(WorkflowDefinitionRepository definitionRepository,
                          WorkflowStepRepository stepRepository,
                          WorkflowInstanceRepository instanceRepository,
                          WorkflowStepLogRepository stepLogRepository,
                          ScreenFlowResolver screenFlowResolver,
                          PlatformAPI platformAPI,
                          ObjectMapper objectMapper,
                          ObjectDataAPI objectDataAPI) {
        this.definitionRepository = definitionRepository;
        this.stepRepository = stepRepository;
        this.instanceRepository = instanceRepository;
        this.stepLogRepository = stepLogRepository;
        this.screenFlowResolver = screenFlowResolver;
        this.platformAPI = platformAPI;
        this.objectMapper = objectMapper;
        this.objectDataAPI = objectDataAPI;
    }

    private UUID currentInstanceId() {
        return platformAPI.currentTenant().instanceId();
    }

    public WorkflowInstance startBySlug(String slug, UUID userId, String sessionId, String submitterIp) {
        return startBySlug(slug, userId, sessionId, submitterIp, null, null);
    }

    /**
     * Inicia una instancia de flujo con soporte de política de acceso (PUBLIC / AUTHENTICATED / ROLE:...)
     * y precarga opcional de un registro de Objeto Dinámico ({@code preloadEntryId}) para flujos de edición/gestión.
     */
    public WorkflowInstance startBySlug(String slug,
                                        UUID userId,
                                        String sessionId,
                                        String submitterIp,
                                        String preloadObjectCode,
                                        UUID preloadEntryId) {
        return startBySlugInTenant(currentInstanceId(), slug, userId, sessionId, submitterIp, preloadObjectCode, preloadEntryId);
    }

    /**
     * Igual que {@link #startBySlug(String, UUID, String, String, String, UUID)} con la instancia (tenant)
     * explícita. La usa la vista pública para visitantes sin sesión: el llamador debe obtener
     * {@code tenantId} del servidor (sitio renderizado), nunca de un parámetro de la petición.
     * La política de acceso se sigue aplicando: sin {@code userId} solo se inician flujos {@code PUBLIC}.
     */
    public WorkflowInstance startBySlugInTenant(UUID tenantId,
                                                String slug,
                                                UUID userId,
                                                String sessionId,
                                                String submitterIp,
                                                String preloadObjectCode,
                                                UUID preloadEntryId) {
        return startBySlugInTenant(tenantId, slug, userId, sessionId, submitterIp, preloadObjectCode, preloadEntryId, null);
    }

    /**
     * Igual que el anterior y con el sitio desde el que se abrió el flujo ({@code siteId}, ya validado por el
     * llamador contra la instancia). Se guarda en el contexto ({@link #SITE_CONTEXT_KEY}) y los registros que
     * creen los pasos con {@code objectBinding} quedan en ese sitio si el objeto es «por sitio».
     */
    public WorkflowInstance startBySlugInTenant(UUID tenantId,
                                                String slug,
                                                UUID userId,
                                                String sessionId,
                                                String submitterIp,
                                                String preloadObjectCode,
                                                UUID preloadEntryId,
                                                UUID siteId) {
        if (tenantId == null) {
            throw new IllegalStateException("No se pudo determinar el sitio del flujo.");
        }
        WorkflowDefinition def = definitionRepository.findBySlugAndInstanceId(slug, tenantId)
                .orElseThrow(() -> new IllegalArgumentException("Flujo de trabajo no encontrado con slug: " + slug));

        if (def.getStatus() != WorkflowStatus.PUBLISHED) {
            throw new IllegalStateException("El flujo de trabajo '" + slug + "' no está publicado actualmente");
        }

        List<WorkflowStep> steps = stepRepository.findByWorkflowIdOrderByOrderIndexAsc(def.getId());

        // ADR-0057: con política PERMISSION y un registro precargado (p. ej. "Gestionar" un pedido), el permiso
        // se mira en el sitio de ESE registro: el encargado de una marca gestiona los pedidos de su marca aunque
        // el flujo esté definido en otro sitio, y no puede gestionar los de otra cambiando la URL.
        UUID policySite = siteId != null ? siteId : def.getSiteId();
        if (isPermissionPolicy(def) && preloadEntryId != null) {
            UUID entrySite = preloadEntrySite(tenantId, steps, preloadObjectCode, preloadEntryId);
            if (entrySite != null) {
                policySite = entrySite;
            }
        }
        enforceAccessPolicy(def, userId, policySite);

        if (steps.isEmpty()) {
            throw new IllegalStateException("El flujo de trabajo no contiene pasos definidos");
        }

        WorkflowStep firstStep = steps.get(0);
        WorkflowInstance instance = new WorkflowInstance(
                tenantId,
                def,
                userId,
                sessionId,
                firstStep.getStepKey(),
                submitterIp
        );

        Map<String, Object> initialContext = new HashMap<>(preloadObjectContext(tenantId, steps, preloadObjectCode, preloadEntryId));
        if (siteId != null) {
            initialContext.put(SITE_CONTEXT_KEY, siteId.toString());
        }
        if (!initialContext.isEmpty()) {
            instance.setContextData(serializeContextData(initialContext));
        }

        WorkflowInstance saved = instanceRepository.save(instance);
        log.info("Workflow started: id={}, slug={}, firstStep={}, preloadedEntry={}, tenant={}",
                saved.getId(), def.getSlug(), firstStep.getStepKey(), preloadEntryId, tenantId);

        platformAPI.publishEvent(new WorkflowStartedEvent(tenantId, saved.getId(), def.getId(), def.getSlug()));

        // Si el primer paso es ACTION_LOGIC o GATE_APPROVAL, procesarlo automáticamente
        if (firstStep.getStepType() == io.blocktics.apps.workflows.domain.StepType.ACTION_LOGIC
                || firstStep.getStepType() == io.blocktics.apps.workflows.domain.StepType.GATE_APPROVAL) {
            advanceAutomatedSteps(saved, parseContextData(saved.getContextData()), steps, tenantId);
            saved = instanceRepository.save(saved);
        }
        return saved;
    }

    private AccessService access;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setAccess(AccessService access) {
        this.access = access;
    }

    /**
     * Políticas: {@code PUBLIC}, {@code AUTHENTICATED}, {@code ROLE:<rol>} (heredada) y, desde ADR-0057,
     * {@code PERMISSION} (el permiso propio del flujo, {@code workflows:{slug}:run}) o
     * {@code PERMISSION:<nombre>} (cualquier permiso). El permiso se mira en el sitio donde corre el flujo.
     */
    private void enforceAccessPolicy(WorkflowDefinition def, UUID userId, UUID siteId) {
        String policy = resolveAccessPolicy(def);
        if ("PUBLIC".equalsIgnoreCase(policy)) {
            return;
        }
        if (userId == null) {
            throw new IllegalStateException("Este flujo requiere iniciar sesión para continuar.");
        }
        String upper = policy.toUpperCase(java.util.Locale.ROOT);
        if (upper.equals("PERMISSION") || upper.startsWith("PERMISSION:")) {
            String required = upper.equals("PERMISSION") ? "" : policy.substring("PERMISSION:".length()).trim();
            if (required.isEmpty()) {
                required = PermissionNames.isValidSegment(def.getSlug()) ? PermissionNames.workflowRun(def.getSlug()) : null;
            }
            if (required == null || access == null || !access.can(required, siteId)) {
                throw new IllegalStateException("No tienes permisos suficientes para ejecutar este flujo.");
            }
            return;
        }
        if (upper.startsWith("ROLE:")) {
            String requiredRole = policy.substring("ROLE:".length()).trim();
            if (!requiredRole.isEmpty()) {
                var user = platformAPI.currentUser();
                boolean hasRole = user != null && user.roles() != null && user.roles().stream()
                        .anyMatch(r -> r.equalsIgnoreCase(requiredRole) || r.equalsIgnoreCase("ROLE_" + requiredRole) || r.equalsIgnoreCase("SUPER_ADMIN"));
                if (!hasRole) {
                    throw new IllegalStateException("No tienes permisos suficientes para ejecutar este flujo.");
                }
            }
        }
    }

    /** {@code true} si el flujo permite visitantes sin sesión ({@code accessPolicy} = {@code PUBLIC}, el valor por defecto). */
    public boolean isPublicWorkflow(WorkflowDefinition def) {
        return def != null && "PUBLIC".equalsIgnoreCase(resolveAccessPolicy(def));
    }

    public String resolveAccessPolicy(WorkflowDefinition def) {
        if (def.getSettingsJson() == null || def.getSettingsJson().isBlank()) {
            return "PUBLIC";
        }
        try {
            JsonNode root = objectMapper.readTree(def.getSettingsJson());
            String policy = root.path("accessPolicy").asString("PUBLIC").trim();
            return policy.isEmpty() ? "PUBLIC" : policy;
        } catch (Exception e) {
            return "PUBLIC";
        }
    }

    private boolean isPermissionPolicy(WorkflowDefinition def) {
        String upper = resolveAccessPolicy(def).toUpperCase(java.util.Locale.ROOT);
        return upper.equals("PERMISSION") || upper.startsWith("PERMISSION:");
    }

    /** Sitio ({@code site_id}) del registro que se precarga, o {@code null}. */
    private UUID preloadEntrySite(UUID tenantId, List<WorkflowStep> steps, String explicitObjectCode, UUID entryId) {
        if (objectDataAPI == null || entryId == null) return null;
        String code = (explicitObjectCode != null && !explicitObjectCode.isBlank())
                ? explicitObjectCode.trim().toLowerCase(java.util.Locale.ROOT)
                : findFirstBoundObjectCode(steps);
        if (code.isEmpty()) return null;
        try {
            Object raw = objectDataAPI.getEntry(tenantId, code, entryId).map(e -> e.get("site_id")).orElse(null);
            if (raw instanceof UUID id) return id;
            return raw != null ? UUID.fromString(raw.toString()) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private Map<String, Object> preloadObjectContext(UUID tenantId,
                                                     List<WorkflowStep> steps,
                                                     String explicitObjectCode,
                                                     UUID entryId) {
        Map<String, Object> ctx = new LinkedHashMap<>();
        if (entryId == null || objectDataAPI == null) {
            return ctx;
        }
        String targetObjectCode = (explicitObjectCode != null && !explicitObjectCode.isBlank())
                ? explicitObjectCode.trim().toLowerCase(java.util.Locale.ROOT)
                : findFirstBoundObjectCode(steps);
        if (targetObjectCode.isEmpty()) {
            return ctx;
        }
        try {
            var entryOpt = objectDataAPI.getEntry(tenantId, targetObjectCode, entryId);
            if (entryOpt.isPresent()) {
                Map<String, Object> record = entryOpt.get();
                for (Map.Entry<String, Object> e : record.entrySet()) {
                    if (e.getValue() != null && !OBJECT_SYSTEM_COLUMNS.contains(e.getKey())) {
                        ctx.put(e.getKey(), normalizeObjectFieldValue(e.getValue()));
                    }
                }
                ctx.put("_object_" + targetObjectCode + "_id", entryId.toString());
                ctx.put("_object_found", true);
            }
        } catch (Exception e) {
            log.warn("No se pudo precargar registro '{}' del objeto '{}': {}", entryId, targetObjectCode, e.getMessage());
        }
        return ctx;
    }

    private String findFirstBoundObjectCode(List<WorkflowStep> steps) {
        if (steps == null) return "";
        for (WorkflowStep step : steps) {
            if (step.getSchemaData() == null || step.getSchemaData().isBlank()) continue;
            try {
                JsonNode root = objectMapper.readTree(step.getSchemaData());
                String code = root.path("objectBinding").path("objectCode").asString("").trim();
                if (!code.isEmpty()) {
                    return code.toLowerCase(java.util.Locale.ROOT);
                }
            } catch (Exception ignored) {
            }
        }
        return "";
    }

    public StepExecutionResult submitStep(UUID instanceId, String stepKey, StepSubmissionRequest request, String submitterIp) {
        return submitStepInTenant(currentInstanceId(), instanceId, stepKey, request, submitterIp);
    }

    /**
     * Igual que {@link #submitStep(UUID, String, StepSubmissionRequest, String)} con la instancia (tenant)
     * explícita, tomada de la {@link WorkflowInstance} ya iniciada (no del usuario autenticado).
     */
    public StepExecutionResult submitStepInTenant(UUID tenantId, UUID instanceId, String stepKey,
                                                  StepSubmissionRequest request, String submitterIp) {
        if (tenantId == null) {
            throw new IllegalStateException("No se pudo determinar el sitio del flujo.");
        }
        WorkflowInstance instance = instanceRepository.findByIdAndInstanceId(instanceId, tenantId)
                .orElseThrow(() -> new IllegalArgumentException("Instancia de flujo no encontrada"));

        if (instance.getStatus() != InstanceStatus.IN_PROGRESS && instance.getStatus() != InstanceStatus.AMENDMENT) {
            throw new IllegalStateException("La instancia ya se encuentra en estado terminal: " + instance.getStatus());
        }

        // Zero-Trust: verify stepKey matches the expected server-side current step
        if (!instance.getCurrentStepKey().equals(stepKey)) {
            throw new IllegalArgumentException("Paso inválido. Se esperaba el paso '" + instance.getCurrentStepKey() + "', pero se recibió '" + stepKey + "'");
        }

        WorkflowDefinition def = instance.getWorkflow();
        List<WorkflowStep> steps = stepRepository.findByWorkflowIdOrderByOrderIndexAsc(def.getId());
        WorkflowStep currentStep = steps.stream()
                .filter(s -> s.getStepKey().equals(stepKey))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Definición del paso no encontrada: " + stepKey));

        Map<String, Object> submittedData = new HashMap<>(request != null && request.getData() != null ? request.getData() : Map.of());
        // Las claves que empiezan por «_» son del servidor (sitio de origen, id del registro enlazado…):
        // nunca se aceptan desde el formulario, o un visitante podría elegir el sitio o el registro a modificar.
        submittedData.keySet().removeIf(k -> k == null || k.startsWith("_"));

        // 1. Zero-Trust Server-Side Schema Validation
        Map<String, String> errors = validateStepData(currentStep, submittedData);
        if (!errors.isEmpty()) {
            log.warn("Validation failed on step {}: {}", stepKey, errors);
            return StepExecutionResult.validationFailure(errors);
        }

        // 2. Merge context data
        Map<String, Object> currentContext = parseContextData(instance.getContextData());
        currentContext.putAll(submittedData);

        // 2.5 Execute Dynamic Object Binding (CREATE / UPSERT / UPDATE / VALIDATE) if configured on the step
        Map<String, String> objectErrors = executeObjectBinding(tenantId, currentStep, currentContext);
        if (!objectErrors.isEmpty()) {
            return StepExecutionResult.validationFailure(objectErrors);
        }

        String updatedContextJson = serializeContextData(currentContext);
        instance.setContextData(updatedContextJson);

        // 3. Resolve Next Step via Declarative ScreenFlow Resolver
        ScreenFlowResolver.StepResolution resolution = screenFlowResolver.resolveNextStep(currentStep, currentContext, steps);

        // 4. Update Instance State
        if (resolution.terminal()) {
            instance.setStatus(resolution.status());
            instance.setCurrentStepKey(resolution.status().name());
        } else {
            instance.setCurrentStepKey(resolution.nextStepKey());
            instance.setStatus(resolution.status());
        }

        // 5. Persist Step Execution Log
        WorkflowStepLog logEntry = new WorkflowStepLog(
                tenantId,
                instance,
                stepKey,
                serializeContextData(submittedData),
                resolution.transitionLog()
        );
        stepLogRepository.save(logEntry);
        WorkflowInstance savedInstance = instanceRepository.save(instance);

        log.info("Step completed: instanceId={}, step={}, nextStep={}, terminal={}, status={}",
                savedInstance.getId(), stepKey, resolution.nextStepKey(), resolution.terminal(), savedInstance.getStatus());

        // 6. Terminal Event Notification or Automated Step Chaining (ACTION_LOGIC / GATE_APPROVAL)
        if (resolution.terminal()) {
            platformAPI.publishEvent(new WorkflowCompletedEvent(
                    tenantId,
                    savedInstance.getId(),
                    def.getId(),
                    def.getSlug(),
                    savedInstance.getStatus()
            ));
            return StepExecutionResult.terminalStatus(savedInstance.getStatus(), "Flujo completado exitosamente con estado " + savedInstance.getStatus());
        }

        return advanceAutomatedSteps(savedInstance, currentContext, steps, tenantId);
    }

    /**
     * Resuelve una compuerta de aprobación ({@code GATE_APPROVAL}) pausada en {@code PENDING_REVIEW}.
     * Soporta actualización automática del Objeto Dinámico vinculado y encadenamiento de pasos {@code ACTION_LOGIC}.
     */
    public StepExecutionResult resolveApprovalGate(UUID instanceId, String decision, String comment, UUID reviewerId) {
        UUID tenantId = currentInstanceId();
        WorkflowInstance instance = instanceRepository.findByIdAndInstanceId(instanceId, tenantId)
                .orElseThrow(() -> new IllegalArgumentException("Instancia de flujo no encontrada"));

        if (instance.getStatus() != InstanceStatus.PENDING_REVIEW) {
            throw new IllegalStateException("La instancia no está pendiente de aprobación (estado actual: " + instance.getStatus() + ")");
        }

        WorkflowDefinition def = instance.getWorkflow();
        List<WorkflowStep> steps = stepRepository.findByWorkflowIdOrderByOrderIndexAsc(def.getId());
        WorkflowStep gateStep = steps.stream()
                .filter(s -> s.getStepKey().equals(instance.getCurrentStepKey()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Paso de aprobación no encontrado: " + instance.getCurrentStepKey()));

        if (gateStep.getStepType() != io.blocktics.apps.workflows.domain.StepType.GATE_APPROVAL) {
            throw new IllegalStateException("El paso actual '" + gateStep.getStepKey() + "' no es una compuerta de aprobación");
        }

        enforceGateRole(gateStep);

        boolean approved = decision != null && (decision.equalsIgnoreCase("APPROVE") || decision.equalsIgnoreCase("APPROVED"));
        String normalizedDecision = approved ? "APPROVED" : "REJECTED";

        Map<String, Object> context = parseContextData(instance.getContextData());
        context.put("_approval_decision", normalizedDecision);
        context.put("_approval_comment", comment != null ? comment.trim() : "");
        if (reviewerId != null) {
            context.put("_approval_reviewer_id", reviewerId.toString());
        }

        applySchemaSetValues(gateStep, approved ? "onApproveSetValues" : "onRejectSetValues", context);

        Map<String, String> objectErrors = executeObjectBinding(tenantId, gateStep, context);
        if (!objectErrors.isEmpty()) {
            return StepExecutionResult.validationFailure(objectErrors);
        }

        instance.setContextData(serializeContextData(context));

        ScreenFlowResolver.StepResolution resolution = resolveGateTransition(gateStep, approved, context, steps);
        if (resolution.terminal()) {
            instance.setStatus(resolution.status());
            instance.setCurrentStepKey(resolution.status().name());
        } else {
            instance.setCurrentStepKey(resolution.nextStepKey());
            instance.setStatus(resolution.status());
        }

        Map<String, Object> auditPayload = new LinkedHashMap<>();
        auditPayload.put("decision", normalizedDecision);
        if (comment != null && !comment.isBlank()) {
            auditPayload.put("comment", comment.trim());
        }
        if (reviewerId != null) {
            auditPayload.put("reviewerId", reviewerId.toString());
        }
        stepLogRepository.save(new WorkflowStepLog(
                tenantId,
                instance,
                gateStep.getStepKey(),
                serializeContextData(auditPayload),
                "GATE_" + normalizedDecision + ": " + resolution.transitionLog()
        ));
        WorkflowInstance saved = instanceRepository.save(instance);

        log.info("Approval gate resolved: instanceId={}, step={}, decision={}, nextStep={}, status={}",
                saved.getId(), gateStep.getStepKey(), normalizedDecision, resolution.nextStepKey(), saved.getStatus());

        if (resolution.terminal()) {
            platformAPI.publishEvent(new WorkflowCompletedEvent(
                    tenantId, saved.getId(), def.getId(), def.getSlug(), saved.getStatus()));
            return StepExecutionResult.terminalStatus(saved.getStatus(),
                    "Decisión registrada (" + normalizedDecision + "). Flujo finalizado.");
        }

        return advanceAutomatedSteps(saved, context, steps, tenantId);
    }

    private StepExecutionResult advanceAutomatedSteps(WorkflowInstance instance,
                                                      Map<String, Object> context,
                                                      List<WorkflowStep> steps,
                                                      UUID tenantId) {
        WorkflowDefinition def = instance.getWorkflow();
        for (int hop = 0; hop < MAX_AUTO_STEPS; hop++) {
            WorkflowStep current = steps.stream()
                    .filter(s -> s.getStepKey().equals(instance.getCurrentStepKey()))
                    .findFirst()
                    .orElse(null);
            if (current == null) {
                return StepExecutionResult.success(instance.getCurrentStepKey(), instance.getStatus(), "Paso completado con éxito");
            }

            if (current.getStepType() == io.blocktics.apps.workflows.domain.StepType.GATE_APPROVAL) {
                instance.setStatus(InstanceStatus.PENDING_REVIEW);
                instanceRepository.save(instance);
                log.info("Workflow paused at GATE_APPROVAL: instanceId={}, step={}", instance.getId(), current.getStepKey());
                return StepExecutionResult.success(current.getStepKey(), InstanceStatus.PENDING_REVIEW,
                        "Tu solicitud fue enviada y está pendiente de aprobación.");
            }

            if (current.getStepType() != io.blocktics.apps.workflows.domain.StepType.ACTION_LOGIC) {
                return StepExecutionResult.success(current.getStepKey(), instance.getStatus(), "Paso completado con éxito");
            }

            // Ejecutar paso automático ACTION_LOGIC
            applySchemaSetValues(current, "setValues", context);
            Map<String, String> objectErrors = executeObjectBinding(tenantId, current, context);
            if (!objectErrors.isEmpty()) {
                return StepExecutionResult.validationFailure(objectErrors);
            }
            instance.setContextData(serializeContextData(context));

            ScreenFlowResolver.StepResolution resolution = screenFlowResolver.resolveNextStep(current, context, steps);
            if (resolution.terminal()) {
                instance.setStatus(resolution.status());
                instance.setCurrentStepKey(resolution.status().name());
            } else {
                instance.setCurrentStepKey(resolution.nextStepKey());
                instance.setStatus(resolution.status());
            }

            stepLogRepository.save(new WorkflowStepLog(
                    tenantId,
                    instance,
                    current.getStepKey(),
                    serializeContextData(Map.of("_auto", true)),
                    "AUTO_ACTION: " + resolution.transitionLog()
            ));
            WorkflowInstance saved = instanceRepository.save(instance);
            log.info("Auto ACTION_LOGIC executed: instanceId={}, step={}, nextStep={}, terminal={}, status={}",
                    saved.getId(), current.getStepKey(), resolution.nextStepKey(), resolution.terminal(), saved.getStatus());

            if (resolution.terminal()) {
                platformAPI.publishEvent(new WorkflowCompletedEvent(
                        tenantId, saved.getId(), def.getId(), def.getSlug(), saved.getStatus()));
                return StepExecutionResult.terminalStatus(saved.getStatus(),
                        "Flujo completado exitosamente con estado " + saved.getStatus());
            }
        }
        return StepExecutionResult.success(instance.getCurrentStepKey(), instance.getStatus(), "Paso completado con éxito");
    }

    private void applySchemaSetValues(WorkflowStep step, String key, Map<String, Object> context) {
        if (step.getSchemaData() == null || step.getSchemaData().isBlank()) return;
        try {
            JsonNode root = objectMapper.readTree(step.getSchemaData());
            JsonNode setNode = root.get(key);
            if (setNode != null && setNode.isObject()) {
                var fields = setNode.properties().iterator();
                while (fields.hasNext()) {
                    var entry = fields.next();
                    JsonNode v = entry.getValue();
                    if (v.isString()) context.put(entry.getKey(), v.asString(""));
                    else if (v.isBoolean()) context.put(entry.getKey(), v.asBoolean(false));
                    else if (v.isNumber()) context.put(entry.getKey(), v.numberValue());
                    else if (!v.isNull()) context.put(entry.getKey(), v.toString());
                }
            }
        } catch (Exception e) {
            log.warn("No se pudo aplicar {} en paso '{}': {}", key, step.getStepKey(), e.getMessage());
        }
    }

    private void enforceGateRole(WorkflowStep gateStep) {
        if (gateStep.getSchemaData() == null || gateStep.getSchemaData().isBlank()) return;
        try {
            JsonNode root = objectMapper.readTree(gateStep.getSchemaData());
            String requiredRole = root.path("requiredRole").asString("").trim();
            if (!requiredRole.isEmpty()) {
                var user = platformAPI.currentUser();
                boolean hasRole = user != null && user.roles() != null && user.roles().stream()
                        .anyMatch(r -> r.equalsIgnoreCase(requiredRole)
                                || r.equalsIgnoreCase("ROLE_" + requiredRole)
                                || r.equalsIgnoreCase("SUPER_ADMIN"));
                if (!hasRole) {
                    throw new IllegalStateException("Se requiere el rol '" + requiredRole + "' para resolver esta aprobación.");
                }
            }
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception ignored) {
        }
    }

    private ScreenFlowResolver.StepResolution resolveGateTransition(WorkflowStep gateStep,
                                                                    boolean approved,
                                                                    Map<String, Object> context,
                                                                    List<WorkflowStep> steps) {
        String transitionsJson = gateStep.getTransitionsJson();
        if (transitionsJson != null && !transitionsJson.isBlank() && !transitionsJson.equals("{}")) {
            try {
                JsonNode root = objectMapper.readTree(transitionsJson);
                String branchKey = approved ? "onApprove" : "onReject";
                if (root.hasNonNull(branchKey)) {
                    String target = root.get(branchKey).asString("").trim();
                    if (!target.isEmpty()) {
                        String upper = target.toUpperCase(java.util.Locale.ROOT);
                        return switch (upper) {
                            case "APPROVED" -> new ScreenFlowResolver.StepResolution(true, null, InstanceStatus.APPROVED, branchKey + " -> APPROVED");
                            case "REJECTED" -> new ScreenFlowResolver.StepResolution(true, null, InstanceStatus.REJECTED, branchKey + " -> REJECTED");
                            case "COMPLETED", "TERMINAL", "END" -> new ScreenFlowResolver.StepResolution(true, null, InstanceStatus.COMPLETED, branchKey + " -> COMPLETED");
                            default -> new ScreenFlowResolver.StepResolution(false, target, InstanceStatus.IN_PROGRESS, branchKey + " -> STEP " + target);
                        };
                    }
                }
            } catch (Exception ignored) {
            }
        }
        // Fallback: si no hay onApprove/onReject explícito ni reglas, resolver terminal con APPROVED / REJECTED
        if (transitionsJson == null || transitionsJson.isBlank() || transitionsJson.equals("{}")) {
            InstanceStatus finalStatus = approved ? InstanceStatus.APPROVED : InstanceStatus.REJECTED;
            return new ScreenFlowResolver.StepResolution(true, null, finalStatus, "DEFAULT_GATE -> " + finalStatus);
        }
        return screenFlowResolver.resolveNextStep(gateStep, context, steps);
    }

    /** Clave del contexto con el sitio desde el que se abrió el flujo. */
    public static final String SITE_CONTEXT_KEY = "_site_id";

    private static UUID contextSiteId(Map<String, Object> context) {
        Object raw = context.get(SITE_CONTEXT_KEY);
        if (raw == null || raw.toString().isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.toString().trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private Map<String, String> executeObjectBinding(UUID tenantId, WorkflowStep step, Map<String, Object> context) {
        Map<String, String> errors = new LinkedHashMap<>();
        if (objectDataAPI == null || step.getSchemaData() == null || step.getSchemaData().isBlank()) {
            return errors;
        }
        try {
            JsonNode root = objectMapper.readTree(step.getSchemaData());
            JsonNode binding = root.get("objectBinding");
            if (binding == null || binding.isNull() || !binding.isObject()) {
                return errors;
            }
            String objectCode = binding.path("objectCode").asString("").trim();
            if (objectCode.isEmpty()) {
                return errors;
            }
            String operation = binding.path("operation").asString("CREATE").trim().toUpperCase();
            String lookupField = binding.path("lookupField").asString("").trim();
            String idCtxKey = "_object_" + objectCode + "_id";

            switch (operation) {
                case "CREATE" -> {
                    Map<String, Object> created = objectDataAPI.createEntry(tenantId, contextSiteId(context), objectCode, context);
                    if (created.get("id") != null) {
                        context.put(idCtxKey, created.get("id").toString());
                    }
                    context.put("_object_found", true);
                    log.info("Workflow step '{}' creó registro en objeto '{}' (id={})", step.getStepKey(), objectCode, created.get("id"));
                }
                case "VALIDATE" -> {
                    var foundOpt = lookupField.isEmpty()
                        ? java.util.Optional.<Map<String, Object>>empty()
                        : objectDataAPI.findFirstByField(tenantId, objectCode, lookupField, context.get(lookupField));
                    if (foundOpt.isPresent()) {
                        Map<String, Object> record = foundOpt.get();
                        for (Map.Entry<String, Object> e : record.entrySet()) {
                            if (e.getValue() != null && !OBJECT_SYSTEM_COLUMNS.contains(e.getKey())) {
                                context.putIfAbsent(e.getKey(), normalizeObjectFieldValue(e.getValue()));
                            }
                        }
                        if (record.get("id") != null) {
                            context.put(idCtxKey, record.get("id").toString());
                        }
                        context.put("_object_found", true);
                    } else {
                        context.put("_object_found", false);
                    }
                }
                case "UPSERT" -> {
                    UUID existingId = resolveObjectRecordId(tenantId, objectCode, lookupField, idCtxKey, context);
                    if (existingId != null) {
                        objectDataAPI.updateEntry(tenantId, objectCode, existingId, context);
                        context.put(idCtxKey, existingId.toString());
                        context.put("_object_found", true);
                    } else {
                        Map<String, Object> created = objectDataAPI.createEntry(tenantId, contextSiteId(context), objectCode, context);
                        if (created.get("id") != null) {
                            context.put(idCtxKey, created.get("id").toString());
                        }
                        context.put("_object_found", true);
                    }
                }
                case "UPDATE" -> {
                    UUID existingId = resolveObjectRecordId(tenantId, objectCode, lookupField, idCtxKey, context);
                    if (existingId == null) {
                        errors.put("_object", "No se encontró un registro existente de '" + objectCode + "' para actualizar.");
                        return errors;
                    }
                    objectDataAPI.updateEntry(tenantId, objectCode, existingId, context);
                    context.put(idCtxKey, existingId.toString());
                    context.put("_object_found", true);
                }
                default -> log.warn("Operación de objeto desconocida '{}' en paso '{}'", operation, step.getStepKey());
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            errors.put("_object", e.getMessage());
        } catch (Exception e) {
            log.error("Error ejecutando enlace de objeto en paso '{}': {}", step.getStepKey(), e.getMessage());
            errors.put("_object", "Error al procesar el objeto dinámico: " + e.getMessage());
        }
        return errors;
    }

    private Object normalizeObjectFieldValue(Object val) {
        if (val == null) return null;
        if (val instanceof java.sql.Date sqlDate) {
            return sqlDate.toLocalDate().toString();
        }
        if (val instanceof java.sql.Timestamp ts) {
            return ts.toInstant().toString();
        }
        if (val instanceof String || val instanceof Number || val instanceof Boolean
                || val instanceof List<?> || val instanceof Map<?, ?>) {
            return val;
        }
        return val.toString();
    }

    private UUID resolveObjectRecordId(UUID tenantId, String objectCode, String lookupField, String idCtxKey, Map<String, Object> context) {
        Object existingIdRaw = context.get(idCtxKey);
        if (existingIdRaw != null && !existingIdRaw.toString().isBlank()) {
            try {
                return UUID.fromString(existingIdRaw.toString().trim());
            } catch (IllegalArgumentException ignored) {}
        }
        if (!lookupField.isEmpty() && context.get(lookupField) != null) {
            var found = objectDataAPI.findFirstByField(tenantId, objectCode, lookupField, context.get(lookupField));
            if (found.isPresent() && found.get().get("id") != null) {
                return UUID.fromString(found.get().get("id").toString());
            }
        }
        return null;
    }

    private Map<String, String> validateStepData(WorkflowStep step, Map<String, Object> data) {
        Map<String, String> errors = new LinkedHashMap<>();
        String schemaJson = step.getSchemaData();
        if (schemaJson == null || schemaJson.isBlank() || schemaJson.equals("{}")) {
            return errors;
        }

        try {
            JsonNode root = objectMapper.readTree(schemaJson);
            JsonNode fields = root.get("fields");
            if (fields != null && fields.isArray()) {
                for (JsonNode field : fields) {
                    String name = field.path("name").asString(null);
                    if (name == null || name.isBlank()) continue;
                    if ("show".equalsIgnoreCase(field.path("mode").asString("capture"))) continue;

                    String label = field.path("label").asString(name);
                    boolean required = field.path("required").asBoolean(false);
                    String type = field.path("type").asString("text").toLowerCase();

                    Object val = data.get(name);
                    boolean isBlank = val == null || val.toString().trim().isEmpty();

                    if (required && isBlank) {
                        errors.put(name, "El campo '" + label + "' es obligatorio");
                        continue;
                    }

                    if (!isBlank) {
                        String strVal = val.toString().trim();
                        if ("email".equals(type) && !EMAIL_PATTERN.matcher(strVal).matches()) {
                            errors.put(name, "El campo '" + label + "' debe tener un formato de correo electrónico válido");
                        } else if ("number".equals(type)) {
                            try {
                                new BigDecimal(strVal);
                            } catch (NumberFormatException e) {
                                errors.put(name, "El campo '" + label + "' debe ser un valor numérico");
                            }
                        } else if ("date".equals(type)) {
                            String dateError = FieldDateBounds.validate(strVal,
                                    field.path("min").asString(null), field.path("max").asString(null), label);
                            if (dateError != null) {
                                errors.put(name, dateError);
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.error("Error reading schemaData for step {}: {}", step.getStepKey(), e.getMessage());
        }

        return errors;
    }

    public Map<String, Object> parseContextData(String contextDataJson) {
        if (contextDataJson == null || contextDataJson.isBlank() || contextDataJson.equals("{}")) {
            return new HashMap<>();
        }
        try {
            return objectMapper.readValue(contextDataJson, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            log.warn("Could not parse contextData JSON: {}", e.getMessage());
            return new HashMap<>();
        }
    }

    private String serializeContextData(Map<String, Object> data) {
        try {
            return objectMapper.writeValueAsString(data != null ? data : Map.of());
        } catch (Exception e) {
            log.error("Could not serialize contextData to JSON: {}", e.getMessage());
            return "{}";
        }
    }
}
