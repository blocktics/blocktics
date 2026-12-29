package io.blocktics.apps.workflows.service;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.workflows.domain.StepType;
import io.blocktics.apps.workflows.domain.WorkflowStatus;
import io.blocktics.apps.workflows.dto.WorkflowDefinitionDto;
import io.blocktics.apps.workflows.dto.WorkflowStepDto;
import io.blocktics.platform.api.MicroAppScaffolderAPI;
import io.blocktics.platform.api.ObjectDataAPI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Genera de forma idempotente los flujos base de una Micro-Aplicación ({@code crear-<code>} y
 * {@code gestionar-<code>}) conectados al Objeto Dinámico publicado (ADR-0055).
 */
@Service
@Transactional
public class WorkflowMicroAppScaffolder implements MicroAppScaffolderAPI {

    private static final Logger log = LoggerFactory.getLogger(WorkflowMicroAppScaffolder.class);

    private final WorkflowService workflowService;
    private final ObjectMapper objectMapper;

    public WorkflowMicroAppScaffolder(WorkflowService workflowService, ObjectMapper objectMapper) {
        this.workflowService = workflowService;
        this.objectMapper = objectMapper;
    }

    @Override
    public WorkflowScaffoldResult scaffoldWorkflowsForObject(ObjectDataAPI.ObjectSummary object, UUID siteId) {
        if (object == null || object.code() == null || object.code().isBlank()) {
            throw new IllegalArgumentException("Se requiere un Objeto Dinámico válido para generar la Micro-App.");
        }
        String code = object.code().trim().toLowerCase(Locale.ROOT);
        String createSlug = "crear-" + code;
        String manageSlug = "gestionar-" + code;

        boolean createdCreate = false;
        if (workflowService.findBySlug(createSlug).isEmpty()) {
            createObjectWorkflow(
                    createSlug,
                    "Crear " + object.name(),
                    "Formulario público para registrar nuevos registros de " + object.name() + ".",
                    siteId,
                    code,
                    "CREATE",
                    "PUBLIC",
                    "Registrar " + object.name(),
                    "Guardar registro",
                    object.fields()
            );
            createdCreate = true;
        }

        boolean createdManage = false;
        if (workflowService.findBySlug(manageSlug).isEmpty()) {
            createObjectWorkflow(
                    manageSlug,
                    "Gestionar " + object.name(),
                    "Flujo autenticado para editar o actualizar un registro existente de " + object.name() + ".",
                    siteId,
                    code,
                    "UPDATE",
                    "AUTHENTICATED",
                    "Actualizar " + object.name(),
                    "Guardar cambios",
                    object.fields()
            );
            createdManage = true;
        }

        log.info("Micro-App workflows scaffolded for object '{}': create={} (new={}), manage={} (new={})",
                code, createSlug, createdCreate, manageSlug, createdManage);
        return new WorkflowScaffoldResult(createSlug, manageSlug, createdCreate, createdManage);
    }

    private void createObjectWorkflow(String slug,
                                      String name,
                                      String description,
                                      UUID siteId,
                                      String objectCode,
                                      String operation,
                                      String accessPolicy,
                                      String stepTitle,
                                      String buttonLabel,
                                      List<Map<String, Object>> objectFields) {
        WorkflowDefinitionDto dto = new WorkflowDefinitionDto();
        dto.setName(name);
        dto.setSlug(slug);
        dto.setCode(slug.replace('-', '_'));
        dto.setDescription(description);
        dto.setSiteId(siteId);
        dto.setCategory("MICRO_APP");
        dto.setStatus(WorkflowStatus.PUBLISHED);
        dto.setSettingsJson("{\"accessPolicy\":\"" + accessPolicy + "\",\"objectCode\":\"" + objectCode + "\"}");

        WorkflowStepDto step = new WorkflowStepDto();
        step.setStepKey("paso_datos");
        step.setTitle(stepTitle);
        step.setStepType(StepType.SCREEN_FORM);
        step.setOrderIndex(0);
        step.setSchemaData(buildStepSchema(objectCode, operation, buttonLabel, objectFields));
        step.setTransitionsJson("{\"onSuccess\":\"TERMINAL\"}");
        dto.setSteps(List.of(step));

        workflowService.create(dto);
    }

    private String buildStepSchema(String objectCode,
                                   String operation,
                                   String buttonLabel,
                                   List<Map<String, Object>> objectFields) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("subtitle", "CREATE".equals(operation)
                ? "Completa los datos para crear un nuevo registro."
                : "Modifica los campos necesarios y guarda los cambios.");
        schema.put("buttonLabel", buttonLabel);

        Map<String, Object> binding = new LinkedHashMap<>();
        binding.put("objectCode", objectCode);
        binding.put("operation", operation);
        schema.put("objectBinding", binding);

        List<Map<String, Object>> wfFields = new ArrayList<>();
        if (objectFields != null) {
            for (Map<String, Object> f : objectFields) {
                if (f.get("name") == null) continue;
                Map<String, Object> wfField = new LinkedHashMap<>();
                wfField.put("name", f.get("name").toString());
                wfField.put("label", f.get("label") != null ? f.get("label").toString() : f.get("name").toString());
                wfField.put("type", f.get("type") != null ? f.get("type").toString() : "text");
                wfField.put("required", Boolean.TRUE.equals(f.get("required")));
                if (f.get("placeholder") != null) {
                    wfField.put("placeholder", f.get("placeholder").toString());
                }
                if (f.get("options") != null) {
                    wfField.put("options", f.get("options"));
                }
                wfFields.add(wfField);
            }
        }
        schema.put("fields", wfFields);

        try {
            return objectMapper.writeValueAsString(schema);
        } catch (Exception e) {
            return "{}";
        }
    }
}
