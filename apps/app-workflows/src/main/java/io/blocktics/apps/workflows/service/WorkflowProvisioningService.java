package io.blocktics.apps.workflows.service;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.workflows.domain.StepType;
import io.blocktics.apps.workflows.domain.WorkflowStatus;
import io.blocktics.apps.workflows.dto.WorkflowDefinitionDto;
import io.blocktics.apps.workflows.dto.WorkflowStepDto;
import io.blocktics.platform.api.WorkflowProvisioningAPI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Aprovisionamiento declarativo e idempotente de Flujos de Trabajo (p. ej. desde {@code workflows.json}
 * de un Site Initializer). Crea el flujo solo si falta; nunca modifica uno existente.
 */
@Service
@Transactional
public class WorkflowProvisioningService implements WorkflowProvisioningAPI {

    private static final Logger log = LoggerFactory.getLogger(WorkflowProvisioningService.class);
    private static final Pattern SAFE_SLUG = Pattern.compile("^[a-z0-9][a-z0-9_-]{0,100}$");

    private final WorkflowService workflowService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public WorkflowProvisioningService(WorkflowService workflowService) {
        this.workflowService = workflowService;
    }

    @Override
    public boolean ensureWorkflow(UUID instanceId, UUID siteId, WorkflowSpec spec) {
        if (instanceId == null) {
            throw new IllegalArgumentException("instanceId es obligatorio.");
        }
        if (spec == null || spec.slug() == null || spec.slug().isBlank()) {
            throw new IllegalArgumentException("workflows.json: cada flujo necesita 'slug'.");
        }
        String slug = spec.slug().trim().toLowerCase(Locale.ROOT);
        if (!SAFE_SLUG.matcher(slug).matches()) {
            throw new IllegalArgumentException("workflows.json: slug inválido '" + spec.slug() + "'. Usa minúsculas, números, '-' y '_'.");
        }
        if (workflowService.existsBySlugInInstance(instanceId, slug)) {
            return false;
        }

        WorkflowDefinitionDto dto = new WorkflowDefinitionDto();
        dto.setSlug(slug);
        dto.setCode(spec.code() != null && !spec.code().isBlank() ? spec.code().trim() : slug.replace('-', '_'));
        dto.setName(spec.name() != null && !spec.name().isBlank() ? spec.name().trim() : slug);
        dto.setDescription(spec.description());
        dto.setSiteId(siteId);
        dto.setCategory(spec.category() != null && !spec.category().isBlank() ? spec.category().trim() : "MICRO_APP");
        dto.setStatus(parseStatus(spec.status()));
        dto.setSettingsJson(requireJson(spec.settingsJson(), "settingsJson", slug));

        List<WorkflowStepDto> steps = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        int idx = 0;
        if (spec.steps() != null) {
            for (StepSpec stepSpec : spec.steps()) {
                if (stepSpec == null) continue;
                String key = stepSpec.stepKey() != null && !stepSpec.stepKey().isBlank()
                        ? stepSpec.stepKey().trim()
                        : "paso_" + (idx + 1);
                if (!keys.add(key)) {
                    throw new IllegalArgumentException("workflows.json: stepKey duplicado '" + key + "' en el flujo '" + slug + "'.");
                }
                WorkflowStepDto step = new WorkflowStepDto();
                step.setStepKey(key);
                step.setTitle(stepSpec.title() != null && !stepSpec.title().isBlank() ? stepSpec.title().trim() : key);
                step.setStepType(parseStepType(stepSpec.stepType(), slug, key));
                step.setOrderIndex(stepSpec.orderIndex() != null ? stepSpec.orderIndex() : idx);
                step.setSchemaData(requireJson(stepSpec.schemaData(), "schemaData", slug + "/" + key));
                step.setTransitionsJson(requireJson(stepSpec.transitionsJson(), "transitions", slug + "/" + key));
                steps.add(step);
                idx++;
            }
        }
        if (steps.isEmpty()) {
            throw new IllegalArgumentException("workflows.json: el flujo '" + slug + "' necesita al menos un paso.");
        }
        dto.setSteps(steps);

        workflowService.createInInstance(instanceId, dto);
        log.info("Flujo declarativo '{}' creado con {} pasos (instance={})", slug, steps.size(), instanceId);
        return true;
    }

    private WorkflowStatus parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return WorkflowStatus.PUBLISHED;
        }
        try {
            return WorkflowStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("workflows.json: estado de flujo no soportado '" + raw + "'.");
        }
    }

    private StepType parseStepType(String raw, String slug, String key) {
        if (raw == null || raw.isBlank()) {
            return StepType.SCREEN_FORM;
        }
        try {
            return StepType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("workflows.json: stepType no soportado '" + raw + "' en " + slug + "/" + key + ".");
        }
    }

    /** Valida que el texto sea JSON de objeto; vacío equivale a {@code {}}. */
    private String requireJson(String raw, String label, String where) {
        if (raw == null || raw.isBlank()) {
            return "{}";
        }
        try {
            if (!objectMapper.readTree(raw).isObject()) {
                throw new IllegalArgumentException("workflows.json: '" + label + "' debe ser un objeto JSON en " + where + ".");
            }
            return raw;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("workflows.json: '" + label + "' no es JSON válido en " + where + ": " + e.getMessage());
        }
    }
}
