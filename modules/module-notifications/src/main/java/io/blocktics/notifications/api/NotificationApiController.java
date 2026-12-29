package io.blocktics.notifications.api;

import io.blocktics.notifications.domain.NotificationPreference;
import io.blocktics.notifications.service.NotificationService;
import io.blocktics.notifications.service.NotificationSseHub;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.notifications.NotificationChannel;
import io.blocktics.platform.notifications.NotificationPriority;
import io.blocktics.platform.notifications.NotificationRequest;
import io.blocktics.platform.notifications.NotificationSummary;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationApiController {

    private final NotificationService notificationService;
    private final NotificationSseHub sseHub;
    private final PlatformAPI platformAPI;

    public NotificationApiController(
            NotificationService notificationService,
            NotificationSseHub sseHub,
            PlatformAPI platformAPI
    ) {
        this.notificationService = notificationService;
        this.sseHub = sseHub;
        this.platformAPI = platformAPI;
    }

    @GetMapping
    @PreAuthorize("@access.can('notifications:read')")
    public List<NotificationSummary> list(
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @RequestParam(defaultValue = "30") int limit
    ) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        UUID userId = platformAPI.currentUser().id();
        return notificationService.listForUser(instanceId, userId, unreadOnly, limit);
    }

    @GetMapping("/unread-count")
    @PreAuthorize("@access.can('notifications:read')")
    public Map<String, Long> unreadCount() {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        UUID userId = platformAPI.currentUser().id();
        return Map.of("unread", notificationService.countUnread(instanceId, userId));
    }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("@access.can('notifications:read')")
    public SseEmitter stream() {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        UUID userId = platformAPI.currentUser().id();
        return sseHub.subscribe(instanceId, userId);
    }

    @PostMapping
    @PreAuthorize("@access.can('notifications:send')")
    public ResponseEntity<Map<String, UUID>> send(@Valid @RequestBody SendNotificationDto body) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        NotificationRequest req = new NotificationRequest(
                instanceId,
                body.recipientUserId(),
                body.recipientEmail(),
                body.category(),
                body.title(),
                body.body(),
                body.actionUrl(),
                body.referenceType(),
                body.referenceId(),
                body.priority(),
                body.channels()
        );
        UUID id = notificationService.send(req);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("id", id));
    }

    @PostMapping("/{id}/read")
    @PreAuthorize("@access.can('notifications:read')")
    public ResponseEntity<Void> markRead(@PathVariable UUID id) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        UUID userId = platformAPI.currentUser().id();
        boolean updated = notificationService.markRead(instanceId, userId, id);
        return updated ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @PostMapping("/read-all")
    @PreAuthorize("@access.can('notifications:read')")
    public Map<String, Integer> markAllRead() {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        UUID userId = platformAPI.currentUser().id();
        return Map.of("updated", notificationService.markAllRead(instanceId, userId));
    }

    @GetMapping("/preferences")
    @PreAuthorize("@access.can('notifications:read')")
    public List<NotificationPreference> listPreferences() {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        UUID userId = platformAPI.currentUser().id();
        return notificationService.listPreferences(instanceId, userId);
    }

    @PutMapping("/preferences")
    @PreAuthorize("@access.can('notifications:read')")
    public NotificationPreference savePreference(@Valid @RequestBody PreferenceDto body) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        UUID userId = platformAPI.currentUser().id();
        return notificationService.savePreference(
                instanceId, userId, body.category(), body.inAppEnabled(), body.emailEnabled());
    }

    public record SendNotificationDto(
            @NotNull UUID recipientUserId,
            String recipientEmail,
            String category,
            @NotBlank String title,
            @NotBlank String body,
            String actionUrl,
            String referenceType,
            String referenceId,
            NotificationPriority priority,
            Set<NotificationChannel> channels
    ) {}

    public record PreferenceDto(
            String category,
            boolean inAppEnabled,
            boolean emailEnabled
    ) {}
}
