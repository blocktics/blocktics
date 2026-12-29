package io.blocktics.backup.service;

import io.blocktics.platform.backup.BackupCategory;
import io.blocktics.platform.backup.BackupScope;

import java.util.Set;
import java.util.UUID;

/**
 * Parámetros de solicitud para crear un respaldo (ADR-0060).
 */
public record BackupRequestDto(
        UUID instanceId,
        UUID siteId,
        BackupScope scope,
        Set<BackupCategory> categories,
        Set<String> moduleIds,
        boolean includeMedia,
        String keyMode,
        String retentionTier,
        UUID actorId,
        String remoteIp
) {}
