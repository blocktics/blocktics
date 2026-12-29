package io.blocktics.notifications.repository;

import io.blocktics.notifications.domain.Notification;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    List<Notification> findByInstanceIdAndRecipientUserIdAndArchivedFalseOrderByCreatedAtDesc(
            UUID instanceId, UUID recipientUserId, Pageable pageable);

    List<Notification> findByInstanceIdAndRecipientUserIdAndReadFalseAndArchivedFalseOrderByCreatedAtDesc(
            UUID instanceId, UUID recipientUserId, Pageable pageable);

    long countByInstanceIdAndRecipientUserIdAndReadFalseAndArchivedFalse(
            UUID instanceId, UUID recipientUserId);

    Optional<Notification> findByIdAndInstanceIdAndRecipientUserId(
            UUID id, UUID instanceId, UUID recipientUserId);

    @Modifying
    @Query("UPDATE Notification n SET n.read = true, n.readAt = :now " +
           "WHERE n.instanceId = :instanceId AND n.recipientUserId = :userId AND n.read = false AND n.archived = false")
    int markAllRead(@Param("instanceId") UUID instanceId,
                    @Param("userId") UUID userId,
                    @Param("now") LocalDateTime now);

    @Modifying
    @Query("UPDATE Notification n SET n.archived = true WHERE n.instanceId = :instanceId")
    int archiveAllByInstance(@Param("instanceId") UUID instanceId);
}
