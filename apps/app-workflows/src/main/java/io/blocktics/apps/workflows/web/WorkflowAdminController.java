package io.blocktics.apps.workflows.web;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.workflows.domain.StepType;
import io.blocktics.apps.workflows.domain.WorkflowStatus;
import io.blocktics.apps.workflows.domain.WorkflowStepLog;
import io.blocktics.apps.workflows.dto.WorkflowDefinitionDto;
import io.blocktics.apps.workflows.dto.WorkflowInstanceDto;
import io.blocktics.apps.workflows.dto.WorkflowStepDto;
import io.blocktics.apps.workflows.engine.WorkflowEngine;
import io.blocktics.apps.workflows.service.WorkflowService;
import io.blocktics.platform.api.ObjectDataAPI;
import io.blocktics.platform.api.PlatformAPI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Controller
@RequestMapping("/admin/workflows")
// ADR-0057: diseñar flujos pide workflows:manage; ver envíos y decidir aprobaciones, sus propios permisos.
@PreAuthorize("@access.can('workflows:manage')")
public class WorkflowAdminController {

    private static final Logger log = LoggerFactory.getLogger(WorkflowAdminController.class);

    private final WorkflowService workflowService;
    private final ObjectMapper objectMapper;
    private final ObjectDataAPI objectDataAPI;
    private final WorkflowEngine workflowEngine;
    private final PlatformAPI platformAPI;

    public WorkflowAdminController(WorkflowService workflowService, ObjectMapper objectMapper) {
        this(workflowService, objectMapper, (ObjectDataAPI) null, null, null);
    }

    @Autowired
    public WorkflowAdminController(WorkflowService workflowService,
                                   ObjectMapper objectMapper,
                                   ObjectProvider<ObjectDataAPI> objectDataAPIProvider,
                                   ObjectProvider<WorkflowEngine> workflowEngineProvider,
                                   ObjectProvider<PlatformAPI> platformAPIProvider) {
        this(workflowService, objectMapper,
                objectDataAPIProvider != null ? objectDataAPIProvider.getIfAvailable() : null,
                workflowEngineProvider != null ? workflowEngineProvider.getIfAvailable() : null,
                platformAPIProvider != null ? platformAPIProvider.getIfAvailable() : null);
    }

    public WorkflowAdminController(WorkflowService workflowService,
                                   ObjectMapper objectMapper,
                                   ObjectDataAPI objectDataAPI) {
        this(workflowService, objectMapper, objectDataAPI, null, null);
    }

    public WorkflowAdminController(WorkflowService workflowService,
                                   ObjectMapper objectMapper,
                                   ObjectDataAPI objectDataAPI,
                                   WorkflowEngine workflowEngine,
                                   PlatformAPI platformAPI) {
        this.workflowService = workflowService;
        this.objectMapper = objectMapper;
        this.objectDataAPI = objectDataAPI;
        this.workflowEngine = workflowEngine;
        this.platformAPI = platformAPI;
    }

    @GetMapping(value = "/objects/catalog", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<List<ObjectDataAPI.ObjectSummary>> objectsCatalog() {
        if (objectDataAPI == null) {
            return ResponseEntity.ok(List.of());
        }
        return ResponseEntity.ok(objectDataAPI.listPublishedObjects());
    }

    @GetMapping
    public String list(@RequestParam(name = "siteId", required = false) UUID siteId, Model model) {
        List<WorkflowDefinitionDto> workflows = siteId != null
                ? workflowService.findBySite(siteId)
                : workflowService.findAll();

        model.addAttribute("workflows", workflows);
        model.addAttribute("siteId", siteId);
        return "workflows/admin/list";
    }

    @GetMapping("/new")
    public String newWorkflow(Model model) {
        WorkflowDefinitionDto dto = new WorkflowDefinitionDto();
        dto.setName("Nuevo Flujo");
        dto.setSlug("nuevo-flujo-" + UUID.randomUUID().toString().substring(0, 6));
        dto.setStatus(WorkflowStatus.DRAFT);
        dto.setCategory("STANDARD");
        dto.setDescription("");

        List<WorkflowStepDto> steps = new ArrayList<>();
        WorkflowStepDto step1 = new WorkflowStepDto();
        step1.setStepKey("pantalla_1");
        step1.setTitle("Pantalla inicial");
        step1.setStepType(StepType.SCREEN_FORM);
        step1.setOrderIndex(0);
        step1.setSchemaData("{\"subtitle\":\"Completa los datos para continuar\",\"buttonLabel\":\"Continuar\",\"fields\":[{\"name\":\"nombre\",\"label\":\"Nombre completo\",\"type\":\"text\",\"required\":true,\"placeholder\":\"Ingresa tu nombre\"}]}");
        step1.setTransitionsJson("{\"onSuccess\":\"TERMINAL\"}");
        steps.add(step1);

        dto.setSteps(steps);
        model.addAttribute("workflow", dto);
        model.addAttribute("initialStepsJson", serializeSteps(steps));
        model.addAttribute("isNew", true);
        return "workflows/admin/form";
    }

    @PostMapping("/new")
    public String create(WorkflowDefinitionDto dto,
                         @RequestParam(name = "stepsJson", required = false) String stepsJson,
                         RedirectAttributes redirectAttributes) {
        try {
            if (stepsJson != null && !stepsJson.isBlank()) {
                List<WorkflowStepDto> parsedSteps = objectMapper.readValue(stepsJson, new TypeReference<List<WorkflowStepDto>>() {});
                dto.setSteps(parsedSteps);
            }
            WorkflowDefinitionDto created = workflowService.create(dto);
            redirectAttributes.addFlashAttribute("successMessage", "Flujo '" + created.getName() + "' creado exitosamente");
            return "redirect:/admin/workflows/" + created.getId() + "/edit";
        } catch (Exception e) {
            log.error("Error creating workflow: {}", e.getMessage());
            redirectAttributes.addFlashAttribute("errorMessage", "Error al crear flujo: " + e.getMessage());
            return "redirect:/admin/workflows/new";
        }
    }

    @GetMapping("/{id}/edit")
    public String edit(@PathVariable UUID id, Model model, RedirectAttributes redirectAttributes) {
        Optional<WorkflowDefinitionDto> dtoOpt = workflowService.findById(id);
        if (dtoOpt.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Flujo de trabajo no encontrado");
            return "redirect:/admin/workflows";
        }

        WorkflowDefinitionDto dto = dtoOpt.get();
        model.addAttribute("workflow", dto);
        model.addAttribute("initialStepsJson", serializeSteps(dto.getSteps()));
        model.addAttribute("isNew", false);
        return "workflows/admin/form";
    }

    @PostMapping("/{id}/edit")
    public String update(@PathVariable UUID id,
                         WorkflowDefinitionDto dto,
                         @RequestParam(name = "stepsJson", required = false) String stepsJson,
                         RedirectAttributes redirectAttributes) {
        try {
            if (stepsJson != null && !stepsJson.isBlank()) {
                List<WorkflowStepDto> parsedSteps = objectMapper.readValue(stepsJson, new TypeReference<List<WorkflowStepDto>>() {});
                dto.setSteps(parsedSteps);
            }
            WorkflowDefinitionDto updated = workflowService.update(id, dto);
            redirectAttributes.addFlashAttribute("successMessage", "Flujo '" + updated.getName() + "' guardado correctamente");
            return "redirect:/admin/workflows/" + id + "/edit";
        } catch (Exception e) {
            log.error("Error updating workflow: {}", e.getMessage());
            redirectAttributes.addFlashAttribute("errorMessage", "Error al actualizar flujo: " + e.getMessage());
            return "redirect:/admin/workflows/" + id + "/edit";
        }
    }

    @GetMapping(value = "/{id}/export", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<byte[]> exportJson(@PathVariable UUID id) {
        Optional<WorkflowDefinitionDto> dtoOpt = workflowService.findById(id);
        if (dtoOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        try {
            WorkflowDefinitionDto wf = dtoOpt.get();
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("name", wf.getName());
            payload.put("slug", wf.getSlug());
            payload.put("category", wf.getCategory());
            payload.put("description", wf.getDescription());
            payload.put("status", wf.getStatus() != null ? wf.getStatus().name() : "DRAFT");
            payload.put("steps", wf.getSteps());

            byte[] bytes = objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(payload)
                    .getBytes(StandardCharsets.UTF_8);
            String filename = (wf.getSlug() != null && !wf.getSlug().isBlank() ? wf.getSlug() : "workflow") + ".workflow.json";
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(bytes);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    @PostMapping("/import")
    public String importJson(@RequestParam("file") MultipartFile file, RedirectAttributes redirectAttributes) {
        if (file == null || file.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Selecciona un archivo JSON de flujo válido.");
            return "redirect:/admin/workflows";
        }
        try {
            String raw = new String(file.getBytes(), StandardCharsets.UTF_8);
            WorkflowDefinitionDto dto = objectMapper.readValue(raw, WorkflowDefinitionDto.class);
            if (dto.getName() == null || dto.getName().isBlank()) {
                dto.setName("Flujo importado");
            }
            String baseSlug = (dto.getSlug() != null && !dto.getSlug().isBlank())
                    ? dto.getSlug()
                    : "flujo-importado";
            dto.setSlug(baseSlug + "-" + UUID.randomUUID().toString().substring(0, 4));
            dto.setStatus(WorkflowStatus.DRAFT);
            if (dto.getCategory() == null || dto.getCategory().isBlank()) {
                dto.setCategory("STANDARD");
            }
            WorkflowDefinitionDto created = workflowService.create(dto);
            redirectAttributes.addFlashAttribute("successMessage", "Flujo '" + created.getName() + "' importado correctamente.");
            return "redirect:/admin/workflows/" + created.getId() + "/edit";
        } catch (Exception e) {
            log.error("Error importing workflow JSON: {}", e.getMessage());
            redirectAttributes.addFlashAttribute("errorMessage", "No se pudo importar el archivo JSON: " + e.getMessage());
            return "redirect:/admin/workflows";
        }
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirectAttributes) {
        try {
            boolean deleted = workflowService.delete(id);
            if (deleted) {
                redirectAttributes.addFlashAttribute("successMessage", "Flujo eliminado exitosamente");
            } else {
                redirectAttributes.addFlashAttribute("errorMessage", "No se encontró el flujo a eliminar");
            }
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", "Error al eliminar flujo: " + e.getMessage());
        }
        return "redirect:/admin/workflows";
    }

    @GetMapping("/{id}/instances")
    @PreAuthorize("@access.can('workflows:submissions:read')")
    public String instances(@PathVariable UUID id, Model model, RedirectAttributes redirectAttributes) {
        Optional<WorkflowDefinitionDto> defOpt = workflowService.findById(id);
        if (defOpt.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Flujo no encontrado");
            return "redirect:/admin/workflows";
        }

        List<WorkflowInstanceDto> instances = workflowService.listInstances(id);
        model.addAttribute("workflow", defOpt.get());
        model.addAttribute("instances", instances);
        return "workflows/admin/instances";
    }

    @GetMapping("/instances/{instanceId}")
    @PreAuthorize("@access.can('workflows:submissions:read')")
    public String instanceDetail(@PathVariable UUID instanceId, Model model, RedirectAttributes redirectAttributes) {
        Optional<WorkflowInstanceDto> instOpt = workflowService.findInstanceById(instanceId);
        if (instOpt.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Instancia no encontrada");
            return "redirect:/admin/workflows";
        }

        List<WorkflowStepLog> logs = workflowService.getStepLogs(instanceId);
        model.addAttribute("instance", instOpt.get());
        model.addAttribute("logs", logs);
        return "workflows/admin/instance-detail";
    }

    @PostMapping("/instances/{instanceId}/decision")
    @PreAuthorize("@access.can('workflows:approve')")
    public String resolveApproval(@PathVariable UUID instanceId,
                                  @RequestParam("decision") String decision,
                                  @RequestParam(name = "comment", required = false) String comment,
                                  RedirectAttributes redirectAttributes) {
        if (workflowEngine == null) {
            redirectAttributes.addFlashAttribute("errorMessage", "Motor de flujos no disponible.");
            return "redirect:/admin/workflows/instances/" + instanceId;
        }
        try {
            UUID reviewerId = (platformAPI != null && platformAPI.currentUser() != null)
                    ? platformAPI.currentUser().id()
                    : null;
            var result = workflowEngine.resolveApprovalGate(instanceId, decision, comment, reviewerId);
            if (result.hasErrors()) {
                redirectAttributes.addFlashAttribute("errorMessage",
                        String.join("; ", result.getFieldErrors().values()));
            } else {
                redirectAttributes.addFlashAttribute("successMessage", result.getMessage());
            }
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/workflows/instances/" + instanceId;
    }

    @GetMapping("/widgets/stats")
    public String statsWidget(Model model) {
        List<WorkflowDefinitionDto> workflows = workflowService.findAll();
        List<WorkflowInstanceDto> instances = workflowService.listAllInstances();

        long published = workflows.stream().filter(w -> w.getStatus() == WorkflowStatus.PUBLISHED).count();
        long totalSubmissions = instances.size();

        model.addAttribute("totalWorkflows", workflows.size());
        model.addAttribute("publishedWorkflows", published);
        model.addAttribute("totalSubmissions", totalSubmissions);
        return "workflows/widgets/stats";
    }

    private String serializeSteps(List<WorkflowStepDto> steps) {
        try {
            return objectMapper.writeValueAsString(steps != null ? steps : List.of());
        } catch (Exception e) {
            return "[]";
        }
    }
}
