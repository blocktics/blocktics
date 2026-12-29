package io.blocktics.apps.workflows.service;

import io.blocktics.apps.workflows.domain.InstanceStatus;
import io.blocktics.apps.workflows.domain.StepType;
import io.blocktics.apps.workflows.domain.WorkflowDefinition;
import io.blocktics.apps.workflows.domain.WorkflowInstance;
import io.blocktics.apps.workflows.domain.WorkflowStatus;
import io.blocktics.apps.workflows.domain.WorkflowStep;
import io.blocktics.apps.workflows.domain.WorkflowStepLog;
import io.blocktics.apps.workflows.dto.WorkflowDefinitionDto;
import io.blocktics.apps.workflows.dto.WorkflowInstanceDto;
import io.blocktics.apps.workflows.dto.WorkflowStepDto;
import io.blocktics.apps.workflows.repository.WorkflowDefinitionRepository;
import io.blocktics.apps.workflows.repository.WorkflowInstanceRepository;
import io.blocktics.apps.workflows.repository.WorkflowStepLogRepository;
import io.blocktics.apps.workflows.repository.WorkflowStepRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.WorkflowDataAPI;
import io.blocktics.platform.event.DynamicPermissionsChangedEvent;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional
public class WorkflowService implements WorkflowDataAPI {

    private static final Logger log = LoggerFactory.getLogger(WorkflowService.class);
    private static final ObjectMapper SETTINGS_MAPPER = new ObjectMapper();

    private final WorkflowDefinitionRepository definitionRepository;
    private final WorkflowStepRepository stepRepository;
    private final WorkflowInstanceRepository instanceRepository;
    private final WorkflowStepLogRepository stepLogRepository;
    private final PlatformAPI platformAPI;

    public WorkflowService(WorkflowDefinitionRepository definitionRepository,
                           WorkflowStepRepository stepRepository,
                           WorkflowInstanceRepository instanceRepository,
                           WorkflowStepLogRepository stepLogRepository,
                           PlatformAPI platformAPI) {
        this.definitionRepository = definitionRepository;
        this.stepRepository = stepRepository;
        this.instanceRepository = instanceRepository;
        this.stepLogRepository = stepLogRepository;
        this.platformAPI = platformAPI;
    }

    private UUID currentInstanceId() {
        return platformAPI.currentTenant().instanceId();
    }

    @Transactional(readOnly = true)
    public List<WorkflowDefinitionDto> findAll() {
        return definitionRepository.findByInstanceIdOrderByCreatedAtDesc(currentInstanceId())
                .stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<WorkflowDefinitionDto> findBySite(UUID siteId) {
        if (siteId == null) {
            return findAll();
        }
        return definitionRepository.findByInstanceIdAndSiteIdOrderByCreatedAtDesc(currentInstanceId(), siteId)
                .stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public Optional<WorkflowDefinitionDto> findById(UUID id) {
        return definitionRepository.findByIdAndInstanceId(id, currentInstanceId())
                .map(this::toDto);
    }

    @Transactional(readOnly = true)
    public boolean existsBySlugInInstance(UUID instanceId, String slug) {
        return definitionRepository.existsByInstanceIdAndSlug(instanceId, slug);
    }

    @Transactional(readOnly = true)
    public Optional<WorkflowDefinitionDto> findBySlug(String slug) {
        return definitionRepository.findBySlugAndInstanceId(slug, currentInstanceId())
                .map(this::toDto);
    }

    @Override
    @Transactional(readOnly = true)
    public List<WorkflowSummary> listPublishedWorkflows() {
        return definitionRepository.findByInstanceIdOrderByCreatedAtDesc(currentInstanceId())
                .stream()
                .filter(d -> d.getStatus() == WorkflowStatus.PUBLISHED)
                .map(this::toSummary)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<WorkflowSummary> findPublishedWorkflow(String slug) {
        if (slug == null || slug.isBlank()) {
            return Optional.empty();
        }
        return definitionRepository.findBySlugAndInstanceId(slug.trim(), currentInstanceId())
                .filter(d -> d.getStatus() == WorkflowStatus.PUBLISHED)
                .map(this::toSummary);
    }

    private WorkflowSummary toSummary(WorkflowDefinition def) {
        String accessPolicy = "PUBLIC";
        if (def.getSettingsJson() != null && !def.getSettingsJson().isBlank()) {
            try {
                JsonNode node = SETTINGS_MAPPER.readTree(def.getSettingsJson());
                String configured = node.path("accessPolicy").asString("").trim();
                if (!configured.isEmpty()) {
                    accessPolicy = configured;
                }
            } catch (Exception ignored) {
            }
        }
        return new WorkflowSummary(
                def.getSlug(),
                def.getName(),
                def.getDescription() != null ? def.getDescription() : "",
                def.getCategory() != null ? def.getCategory() : "STANDARD",
                accessPolicy
        );
    }

    public WorkflowDefinitionDto create(WorkflowDefinitionDto dto) {
        return createInInstance(currentInstanceId(), dto);
    }

    /**
     * Igual que {@link #create(WorkflowDefinitionDto)} con la instancia explícita, para
     * aprovisionamiento declarativo sin usuario autenticado.
     */
    public WorkflowDefinitionDto createInInstance(UUID instanceId, WorkflowDefinitionDto dto) {
        if (definitionRepository.existsByInstanceIdAndSlug(instanceId, dto.getSlug())) {
            throw new IllegalArgumentException("Ya existe un flujo con el slug '" + dto.getSlug() + "'");
        }

        WorkflowDefinition def = new WorkflowDefinition();
        def.setInstanceId(instanceId);
        def.setSiteId(dto.getSiteId());
        def.setName(dto.getName());
        def.setSlug(dto.getSlug());
        def.setCode(dto.getCode());
        def.setDescription(dto.getDescription());
        def.setCategory(dto.getCategory() != null ? dto.getCategory() : "STANDARD");
        def.setStatus(dto.getStatus() != null ? dto.getStatus() : WorkflowStatus.DRAFT);
        def.setDefinitionVersion(dto.getDefinitionVersion() != null ? dto.getDefinitionVersion() : 1);
        def.setSettingsJson(dto.getSettingsJson() != null ? dto.getSettingsJson() : "{}");

        if (dto.getSteps() != null && !dto.getSteps().isEmpty()) {
            for (WorkflowStepDto stepDto : dto.getSteps()) {
                WorkflowStep step = new WorkflowStep();
                step.setStepKey(stepDto.getStepKey());
                step.setTitle(stepDto.getTitle());
                step.setStepType(stepDto.getStepType() != null ? stepDto.getStepType() : StepType.SCREEN_FORM);
                step.setOrderIndex(stepDto.getOrderIndex() != null ? stepDto.getOrderIndex() : 0);
                step.setSchemaData(stepDto.getSchemaData() != null ? stepDto.getSchemaData() : "{}");
                step.setTransitionsJson(stepDto.getTransitionsJson() != null ? stepDto.getTransitionsJson() : "{}");
                def.addStep(step);
            }
        }

        WorkflowDefinition saved = definitionRepository.save(def);
        log.info("Workflow created: id={}, slug={}, tenant={}", saved.getId(), saved.getSlug(), instanceId);
        permissionsChanged(instanceId);
        return toDto(saved);
    }

    public WorkflowDefinitionDto update(UUID id, WorkflowDefinitionDto dto) {
        UUID instanceId = currentInstanceId();
        WorkflowDefinition def = definitionRepository.findByIdAndInstanceId(id, instanceId)
                .orElseThrow(() -> new IllegalArgumentException("Workflow no encontrado con id " + id));

        if (definitionRepository.existsByInstanceIdAndSlugAndIdNot(instanceId, dto.getSlug(), id)) {
            throw new IllegalArgumentException("Ya existe otro flujo con el slug '" + dto.getSlug() + "'");
        }

        def.setName(dto.getName());
        def.setSlug(dto.getSlug());
        def.setCode(dto.getCode());
        def.setSiteId(dto.getSiteId());
        def.setDescription(dto.getDescription());
        if (dto.getCategory() != null) def.setCategory(dto.getCategory());
        if (dto.getStatus() != null) def.setStatus(dto.getStatus());
        if (dto.getSettingsJson() != null) def.setSettingsJson(dto.getSettingsJson());
        if (dto.getDefinitionVersion() != null) def.setDefinitionVersion(dto.getDefinitionVersion());

        if (dto.getSteps() != null) {
            def.getSteps().clear();
            for (WorkflowStepDto sDto : dto.getSteps()) {
                WorkflowStep step = new WorkflowStep();
                step.setStepKey(sDto.getStepKey());
                step.setTitle(sDto.getTitle());
                step.setStepType(sDto.getStepType() != null ? sDto.getStepType() : StepType.SCREEN_FORM);
                step.setOrderIndex(sDto.getOrderIndex() != null ? sDto.getOrderIndex() : 0);
                step.setSchemaData(sDto.getSchemaData() != null ? sDto.getSchemaData() : "{}");
                step.setTransitionsJson(sDto.getTransitionsJson() != null ? sDto.getTransitionsJson() : "{}");
                def.addStep(step);
            }
        }

        WorkflowDefinition saved = definitionRepository.save(def);
        log.info("Workflow updated: id={}, slug={}, tenant={}", saved.getId(), saved.getSlug(), instanceId);
        permissionsChanged(instanceId);
        return toDto(saved);
    }

    public boolean delete(UUID id) {
        UUID instanceId = currentInstanceId();
        Optional<WorkflowDefinition> defOpt = definitionRepository.findByIdAndInstanceId(id, instanceId);
        if (defOpt.isEmpty()) {
            return false;
        }
        definitionRepository.delete(defOpt.get());
        log.info("Workflow deleted: id={}, tenant={}", id, instanceId);
        permissionsChanged(instanceId);
        return true;
    }

    /** ADR-0057 §4: cada flujo publicado tiene su permiso workflows:{slug}:run. */
    private void permissionsChanged(UUID instanceId) {
        if (platformAPI != null && instanceId != null) {
            platformAPI.publishEvent(new DynamicPermissionsChangedEvent(instanceId));
        }
    }

    @Transactional(readOnly = true)
    public List<WorkflowInstanceDto> listInstances(UUID workflowId) {
        UUID instanceId = currentInstanceId();
        return instanceRepository.findByWorkflowIdAndInstanceIdOrderByCreatedAtDesc(workflowId, instanceId)
                .stream()
                .map(this::toInstanceDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<WorkflowInstanceDto> listAllInstances() {
        UUID instanceId = currentInstanceId();
        return instanceRepository.findByInstanceIdOrderByCreatedAtDesc(instanceId)
                .stream()
                .map(this::toInstanceDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public Optional<WorkflowInstanceDto> findInstanceById(UUID id) {
        return instanceRepository.findByIdAndInstanceId(id, currentInstanceId())
                .map(this::toInstanceDto);
    }

    @Transactional(readOnly = true)
    public List<WorkflowStepLog> getStepLogs(UUID instanceId) {
        // verify instance ownership
        WorkflowInstance inst = instanceRepository.findByIdAndInstanceId(instanceId, currentInstanceId())
                .orElseThrow(() -> new IllegalArgumentException("Instancia no encontrada"));
        return stepLogRepository.findByWorkflowInstanceIdOrderByCreatedAtAsc(inst.getId());
    }

    @Transactional(readOnly = true)
    public long countInstances(UUID workflowId) {
        return instanceRepository.countByWorkflowIdAndInstanceId(workflowId, currentInstanceId());
    }

    public WorkflowDefinitionDto toDto(WorkflowDefinition entity) {
        if (entity == null) return null;
        WorkflowDefinitionDto dto = new WorkflowDefinitionDto();
        dto.setId(entity.getId());
        dto.setSiteId(entity.getSiteId());
        dto.setName(entity.getName());
        dto.setSlug(entity.getSlug());
        dto.setCode(entity.getCode());
        dto.setDescription(entity.getDescription());
        dto.setCategory(entity.getCategory());
        dto.setStatus(entity.getStatus());
        dto.setDefinitionVersion(entity.getDefinitionVersion());
        dto.setSettingsJson(entity.getSettingsJson());
        dto.setCreatedAt(entity.getCreatedAt());
        dto.setUpdatedAt(entity.getUpdatedAt());

        if (entity.getSteps() != null) {
            List<WorkflowStepDto> stepDtos = entity.getSteps().stream()
                    .map(s -> new WorkflowStepDto(
                            s.getId(),
                            s.getStepKey(),
                            s.getTitle(),
                            s.getStepType(),
                            s.getOrderIndex(),
                            s.getSchemaData(),
                            s.getTransitionsJson()
                    ))
                    .toList();
            dto.setSteps(new ArrayList<>(stepDtos));
        }
        return dto;
    }

    public WorkflowInstanceDto toInstanceDto(WorkflowInstance entity) {
        if (entity == null) return null;
        WorkflowInstanceDto dto = new WorkflowInstanceDto();
        dto.setId(entity.getId());
        dto.setWorkflowId(entity.getWorkflow() != null ? entity.getWorkflow().getId() : null);
        dto.setWorkflowName(entity.getWorkflow() != null ? entity.getWorkflow().getName() : "");
        dto.setWorkflowSlug(entity.getWorkflow() != null ? entity.getWorkflow().getSlug() : "");
        dto.setCurrentStepKey(entity.getCurrentStepKey());
        dto.setStatus(entity.getStatus());
        dto.setSubmitterIp(entity.getSubmitterIp());
        dto.setCreatedAt(entity.getCreatedAt());
        dto.setUpdatedAt(entity.getUpdatedAt());
        return dto;
    }
}
