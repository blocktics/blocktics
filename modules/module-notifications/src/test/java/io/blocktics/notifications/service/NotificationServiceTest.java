package io.blocktics.notifications.service;

import io.blocktics.notifications.domain.EmailDeliveryStatus;
import io.blocktics.notifications.domain.Notification;
import io.blocktics.notifications.domain.NotificationPreference;
import io.blocktics.notifications.repository.NotificationPreferenceRepository;
import io.blocktics.notifications.repository.NotificationRepository;
import io.blocktics.platform.notifications.NotificationChannel;
import io.blocktics.platform.notifications.NotificationPriority;
import io.blocktics.platform.notifications.NotificationRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationServiceTest {

    private NotificationRepository notificationRepository;
    private NotificationPreferenceRepository preferenceRepository;
    private NotificationEmailDispatcher emailDispatcher;
    private NotificationSseHub sseHub;
    private NotificationService service;

    @BeforeEach
    void setUp() {
        notificationRepository = mock(NotificationRepository.class);
        preferenceRepository = mock(NotificationPreferenceRepository.class);
        emailDispatcher = mock(NotificationEmailDispatcher.class);
        sseHub = new NotificationSseHub();
        service = new NotificationService(notificationRepository, preferenceRepository, emailDispatcher, sseHub);

        when(notificationRepository.save(any(Notification.class))).thenAnswer(inv -> inv.getArgument(0));
        when(preferenceRepository.findByInstanceIdAndUserIdAndCategory(any(), any(), any())).thenReturn(Optional.empty());
    }

    @Test
    void sendInAppAndEmailDispatchesEmailWhenAllowed() {
        UUID instanceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        NotificationRequest req = NotificationRequest.inAppAndEmail(
                instanceId, userId, "student@edu.org",
                "academic.enrollment", "Matrícula confirmada", "Has sido matriculado en Cálculo I",
                "/admin/academic/enrollments", "ENROLLMENT", "enr-1"
        );

        service.send(req);

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(captor.capture());
        verify(emailDispatcher).sendEmail(any(Notification.class));

        Notification saved = captor.getValue();
        assertEquals(instanceId, saved.getInstanceId());
        assertEquals(userId, saved.getRecipientUserId());
        assertEquals(EmailDeliveryStatus.SENT, saved.getEmailStatus());
        assertFalse(saved.isRead());
    }

    @Test
    void sendRespectsEmailOptOutPreference() {
        UUID instanceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        NotificationPreference pref = new NotificationPreference();
        pref.setInstanceId(instanceId);
        pref.setUserId(userId);
        pref.setCategory("academic.grade");
        pref.setInAppEnabled(true);
        pref.setEmailEnabled(false);

        when(preferenceRepository.findByInstanceIdAndUserIdAndCategory(instanceId, userId, "academic.grade"))
                .thenReturn(Optional.of(pref));

        NotificationRequest req = new NotificationRequest(
                instanceId, userId, "student@edu.org", "academic.grade",
                "Nota publicada", "Tu nota en Parcial 1 es 90", "/admin/academic/grades",
                "GRADE", "g-1", NotificationPriority.HIGH,
                Set.of(NotificationChannel.IN_APP, NotificationChannel.EMAIL)
        );

        service.send(req);

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(captor.capture());
        verify(emailDispatcher, never()).sendEmail(any());
        assertEquals(EmailDeliveryStatus.SKIPPED_BY_PREFERENCE, captor.getValue().getEmailStatus());
    }

    @Test
    void sendRecordsFailureWithoutThrowingWhenEmailProviderFails() {
        doThrow(new RuntimeException("SMTP timeout")).when(emailDispatcher).sendEmail(any());
        UUID instanceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        service.send(NotificationRequest.inAppAndEmail(
                instanceId, userId, "student@edu.org",
                "academic.enrollment", "Aviso", "Detalle", null, null, null
        ));

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(captor.capture());
        assertEquals(EmailDeliveryStatus.FAILED, captor.getValue().getEmailStatus());
        assertTrue(captor.getValue().getEmailError().contains("SMTP timeout"));
    }
}
