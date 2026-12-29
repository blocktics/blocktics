package io.blocktics.apps.workflows.api;

import io.blocktics.apps.workflows.domain.WorkflowInstance;
import io.blocktics.apps.workflows.dto.StepExecutionResult;
import io.blocktics.apps.workflows.dto.StepSubmissionRequest;
import io.blocktics.apps.workflows.dto.WorkflowDefinitionDto;
import io.blocktics.apps.workflows.dto.WorkflowInstanceDto;
import io.blocktics.apps.workflows.engine.WorkflowEngine;
import io.blocktics.apps.workflows.service.WorkflowService;
import io.blocktics.platform.api.PlatformAPI;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/workflows")
public class WorkflowApiController {

    private final WorkflowService workflowService;
    private final WorkflowEngine workflowEngine;
    private final PlatformAPI platformAPI;

    public WorkflowApiController(WorkflowService workflowService,
                                  WorkflowEngine workflowEngine,
                                  PlatformAPI platformAPI) {
        this.workflowService = workflowService;
        this.workflowEngine = workflowEngine;
        this.platformAPI = platformAPI;
    }

    @GetMapping
    public ResponseEntity<List<WorkflowDefinitionDto>> list() {
        return ResponseEntity.ok(workflowService.findAll());
    }

    @GetMapping("/{slug}")
    public ResponseEntity<WorkflowDefinitionDto> getBySlug(@PathVariable String slug) {
        return workflowService.findBySlug(slug)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/{slug}/start")
    public ResponseEntity<?> start(@PathVariable String slug,
                                   HttpServletRequest request,
                                   HttpSession session) {
        try {
            UUID userId = null;
            try {
                if (platformAPI.currentUser() != null) {
                    userId = platformAPI.currentUser().id();
                }
            } catch (Exception ignored) {}

            WorkflowInstance instance = workflowEngine.startBySlug(slug, userId, session.getId(), request.getRemoteAddr());
            return ResponseEntity.ok(Map.of(
                    "instanceId", instance.getId(),
                    "workflowSlug", slug,
                    "currentStepKey", instance.getCurrentStepKey(),
                    "status", instance.getStatus()
            ));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/instances/{instanceId}/step")
    public ResponseEntity<?> submitStep(@PathVariable UUID instanceId,
                                        @RequestParam String stepKey,
                                        @RequestBody StepSubmissionRequest body,
                                        HttpServletRequest request) {
        try {
            StepExecutionResult result = workflowEngine.submitStep(instanceId, stepKey, body, request.getRemoteAddr());
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/instances/{instanceId}")
    public ResponseEntity<WorkflowInstanceDto> getInstance(@PathVariable UUID instanceId) {
        return workflowService.findInstanceById(instanceId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }
}
