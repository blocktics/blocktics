package io.blocktics.backup.repository;

import io.blocktics.backup.domain.BackupAuditEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface BackupAuditEventRepository extends JpaRepository<BackupAuditEvent, UUID> {

    List<BackupAuditEvent> findTop30ByInstanceIdOrderByCreatedAtDesc(UUID instanceId);
}
