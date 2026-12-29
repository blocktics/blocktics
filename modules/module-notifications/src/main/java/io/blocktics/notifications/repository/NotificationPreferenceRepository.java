package io.blocktics.notifications.repository;

import io.blocktics.notifications.domain.NotificationPreference;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NotificationPreferenceRepository extends JpaRepository<NotificationPreference, UUID> {

    Optional<NotificationPreference> findByInstanceIdAndUserIdAndCategory(
            UUID instanceId, UUID userId, String category);

    List<NotificationPreference> findByInstanceIdAndUserId(UUID instanceId, UUID userId);
}
