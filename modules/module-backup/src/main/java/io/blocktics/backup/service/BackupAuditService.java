package io.blocktics.backup.service;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.backup.crypto.BackupCrypto;
import io.blocktics.backup.domain.BackupAuditEvent;
import io.blocktics.backup.repository.BackupAuditEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Auditoría de operaciones de respaldo sin PII ni secretos (ADR-0060 §3.3).
 */
@Service
public class BackupAuditService {

    private static final Logger log = LoggerFactory.getLogger(BackupAuditService.class);

    private final BackupAuditEventRepository auditRepository;
    private final ObjectMapper objectMapper;

    public BackupAuditService(BackupAuditEventRepository auditRepository, ObjectMapper objectMapper) {
        this.auditRepository = auditRepository;
        this.objectMapper = objectMapper;
    }

    public void record(UUID instanceId, UUID snapshotId, UUID actorId, String action,
                       String status, Map<String, Object> details, String remoteIp) {
        try {
            BackupAuditEvent event = new BackupAuditEvent();
            event.setInstanceId(instanceId);
            event.setSnapshotId(snapshotId);
            event.setActorId(actorId);
            event.setAction(action);
            event.setStatus(status);
            if (details != null && !details.isEmpty()) {
                event.setDetailsJson(objectMapper.writeValueAsString(details));
            }
            if (remoteIp != null && !remoteIp.isBlank()) {
                event.setIpHash(BackupCrypto.sha256Hex(remoteIp.trim().getBytes(StandardCharsets.UTF_8)));
            }
            auditRepository.save(event);
        } catch (Exception e) {
            log.warn("No se pudo persistir evento de auditoría de respaldo [action={}]: {}", action, e.getMessage());
        }
    }

    public List<BackupAuditEvent> listRecent(UUID instanceId) {
        return auditRepository.findTop30ByInstanceIdOrderByCreatedAtDesc(instanceId);
    }
}
