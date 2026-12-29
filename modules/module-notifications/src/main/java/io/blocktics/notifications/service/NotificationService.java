package io.blocktics.notifications.service;

import io.blocktics.notifications.domain.EmailDeliveryStatus;
import io.blocktics.notifications.domain.Notification;
import io.blocktics.notifications.domain.NotificationPreference;
import io.blocktics.notifications.repository.NotificationPreferenceRepository;
import io.blocktics.notifications.repository.NotificationRepository;
import io.blocktics.platform.notifications.NotificationAPI;
import io.blocktics.platform.notifications.NotificationChannel;
import io.blocktics.platform.notifications.NotificationRequest;
import io.blocktics.platform.notifications.NotificationSummary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class NotificationService implements NotificationAPI {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notificationRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final NotificationEmailDispatcher emailDispatcher;
    private final NotificationSseHub sseHub;

    public NotificationService(
            NotificationRepository notificationRepository,
            NotificationPreferenceRepository preferenceRepository,
            NotificationEmailDispatcher emailDispatcher,
            NotificationSseHub sseHub
    ) {
        this.notificationRepository = notificationRepository;
        this.preferenceRepository = preferenceRepository;
        this.emailDispatcher = emailDispatcher;
        this.sseHub = sseHub;
    }

    @Override
    @Transactional
    public UUID send(NotificationRequest request) {
        // Los avisos de seguridad no se silencian: quien robara una sesión podría apagarlos antes de actuar
        Optional<NotificationPreference> pref = request.category().startsWith("security.") ? Optional.empty()
                : resolvePreference(request.instanceId(), request.recipientUserId(), request.category());

        boolean inAppAllowed = pref.map(NotificationPreference::isInAppEnabled).orElse(true);
        boolean emailAllowed = pref.map(NotificationPreference::isEmailEnabled).orElse(true);

        Notification notification = new Notification();
        notification.setInstanceId(request.instanceId());
        notification.setRecipientUserId(request.recipientUserId());
        notification.setRecipientEmail(request.recipientEmail());
        notification.setCategory(request.category());
        notification.setPriority(request.priority());
        notification.setTitle(request.title());
        notification.setBody(request.body());
        notification.setActionUrl(request.actionUrl());
        notification.setReferenceType(request.referenceType());
        notification.setReferenceId(request.referenceId());

        if (!request.channels().contains(NotificationChannel.IN_APP) || !inAppAllowed) {
            notification.setRead(true);
            notification.setReadAt(LocalDateTime.now());
        }

        boolean wantsEmail = request.channels().contains(NotificationChannel.EMAIL)
                && request.recipientEmail() != null
                && !request.recipientEmail().isBlank();

        if (wantsEmail) {
            if (!emailAllowed) {
                notification.setEmailStatus(EmailDeliveryStatus.SKIPPED_BY_PREFERENCE);
            } else {
                try {
                    emailDispatcher.sendEmail(notification);
                    notification.setEmailStatus(EmailDeliveryStatus.SENT);
                } catch (Exception ex) {
                    log.warn("Fallo al despachar correo de notificación (category={}): {}",
                            request.category(), ex.getMessage());
                    notification.setEmailStatus(EmailDeliveryStatus.FAILED);
                    notification.setEmailError(truncate(ex.getMessage(), 500));
                }
            }
        } else {
            notification.setEmailStatus(EmailDeliveryStatus.NOT_REQUESTED);
        }

        Notification saved = notificationRepository.save(notification);
        if (request.channels().contains(NotificationChannel.IN_APP) && inAppAllowed) {
            sseHub.publish(request.instanceId(), request.recipientUserId(), toSummary(saved));
        }
        return saved.getId();
    }

    @Override
    @Transactional(readOnly = true)
    public long countUnread(UUID instanceId, UUID userId) {
        return notificationRepository
                .countByInstanceIdAndRecipientUserIdAndReadFalseAndArchivedFalse(instanceId, userId);
    }

    @Transactional(readOnly = true)
    public List<NotificationSummary> listForUser(UUID instanceId, UUID userId, boolean unreadOnly, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        PageRequest page = PageRequest.of(0, safeLimit);
        List<Notification> items = unreadOnly
                ? notificationRepository.findByInstanceIdAndRecipientUserIdAndReadFalseAndArchivedFalseOrderByCreatedAtDesc(instanceId, userId, page)
                : notificationRepository.findByInstanceIdAndRecipientUserIdAndArchivedFalseOrderByCreatedAtDesc(instanceId, userId, page);
        return items.stream().map(this::toSummary).toList();
    }

    @Transactional
    public boolean markRead(UUID instanceId, UUID userId, UUID notificationId) {
        Optional<Notification> found = notificationRepository
                .findByIdAndInstanceIdAndRecipientUserId(notificationId, instanceId, userId);
        if (found.isEmpty()) {
            return false;
        }
        Notification n = found.get();
        n.markAsRead();
        notificationRepository.save(n);
        return true;
    }

    @Transactional
    public int markAllRead(UUID instanceId, UUID userId) {
        return notificationRepository.markAllRead(instanceId, userId, LocalDateTime.now());
    }

    @Transactional
    public NotificationPreference savePreference(
            UUID instanceId, UUID userId, String category, boolean inAppEnabled, boolean emailEnabled) {
        String normalized = (category == null || category.isBlank()) ? "*" : category.trim();
        NotificationPreference pref = preferenceRepository
                .findByInstanceIdAndUserIdAndCategory(instanceId, userId, normalized)
                .orElseGet(() -> {
                    NotificationPreference created = new NotificationPreference();
                    created.setInstanceId(instanceId);
                    created.setUserId(userId);
                    created.setCategory(normalized);
                    return created;
                });
        pref.setInAppEnabled(inAppEnabled);
        pref.setEmailEnabled(emailEnabled);
        return preferenceRepository.save(pref);
    }

    @Transactional(readOnly = true)
    public List<NotificationPreference> listPreferences(UUID instanceId, UUID userId) {
        return preferenceRepository.findByInstanceIdAndUserId(instanceId, userId);
    }

    @Transactional
    public int archiveAllByInstance(UUID instanceId) {
        return notificationRepository.archiveAllByInstance(instanceId);
    }

    private Optional<NotificationPreference> resolvePreference(UUID instanceId, UUID userId, String category) {
        return preferenceRepository.findByInstanceIdAndUserIdAndCategory(instanceId, userId, category)
                .or(() -> preferenceRepository.findByInstanceIdAndUserIdAndCategory(instanceId, userId, "*"));
    }

    private NotificationSummary toSummary(Notification n) {
        return new NotificationSummary(
                n.getId(),
                n.getInstanceId(),
                n.getRecipientUserId(),
                n.getCategory(),
                n.getTitle(),
                n.getBody(),
                n.getActionUrl(),
                n.getPriority(),
                n.isRead(),
                n.getCreatedAt(),
                n.getReadAt()
        );
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
}
