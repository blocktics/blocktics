package io.blocktics.notifications.web;

import io.blocktics.notifications.service.NotificationService;
import io.blocktics.platform.api.PlatformAPI;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.UUID;

@Controller
@RequestMapping("/admin/notifications")
public class NotificationAdminController {

    private final NotificationService notificationService;
    private final PlatformAPI platformAPI;

    public NotificationAdminController(NotificationService notificationService, PlatformAPI platformAPI) {
        this.notificationService = notificationService;
        this.platformAPI = platformAPI;
    }

    @GetMapping
    @PreAuthorize("@access.can('notifications:read')")
    public String inbox(@RequestParam(defaultValue = "false") boolean unreadOnly, Model model) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        UUID userId = platformAPI.currentUser().id();
        model.addAttribute("notifications", notificationService.listForUser(instanceId, userId, unreadOnly, 50));
        model.addAttribute("unreadCount", notificationService.countUnread(instanceId, userId));
        model.addAttribute("unreadOnly", unreadOnly);
        return "notifications/admin/list";
    }

    @PostMapping("/{id}/read")
    @PreAuthorize("@access.can('notifications:read')")
    public String markRead(@PathVariable UUID id) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        UUID userId = platformAPI.currentUser().id();
        notificationService.markRead(instanceId, userId, id);
        return "redirect:/admin/notifications";
    }

    @PostMapping("/read-all")
    @PreAuthorize("@access.can('notifications:read')")
    public String markAllRead() {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        UUID userId = platformAPI.currentUser().id();
        notificationService.markAllRead(instanceId, userId);
        return "redirect:/admin/notifications";
    }

    @GetMapping("/widgets/unread")
    @PreAuthorize("@access.can('notifications:read')")
    public String unreadWidget(Model model) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        UUID userId = platformAPI.currentUser().id();
        model.addAttribute("unreadCount", notificationService.countUnread(instanceId, userId));
        model.addAttribute("recent", notificationService.listForUser(instanceId, userId, true, 5));
        return "notifications/widgets/unread";
    }
}
