package io.blocktics.backup.repository;

import io.blocktics.backup.domain.BackupSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BackupSnapshotRepository extends JpaRepository<BackupSnapshot, UUID> {

    List<BackupSnapshot> findTop50ByInstanceIdOrderByCreatedAtDesc(UUID instanceId);

    Optional<BackupSnapshot> findByIdAndInstanceId(UUID id, UUID instanceId);

    List<BackupSnapshot> findByStatusAndExpiresAtBefore(String status, Instant threshold);

    List<BackupSnapshot> findByInstanceIdAndRetentionTierAndStatusOrderByCreatedAtDesc(
            UUID instanceId, String retentionTier, String status);
}
