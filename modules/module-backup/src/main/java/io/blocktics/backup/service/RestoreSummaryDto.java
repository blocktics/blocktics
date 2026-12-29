package io.blocktics.backup.service;

import io.blocktics.platform.backup.RestoreReport;

import java.util.List;
import java.util.UUID;

/**
 * Resumen de una simulación ({@code dry-run}) o ejecución de restauración (Fase 2 de ADR-0060).
 */
public record RestoreSummaryDto(
        boolean dryRun,
        String stagingToken,
        String sourceScope,
        String sourceInstanceId,
        String createdAt,
        String archiveSha256,
        UUID safetySnapshotId,
        List<String> manifestWarnings,
        List<RestoreReport> moduleReports
) {
    public long totalCreated() {
        return moduleReports.stream().mapToLong(RestoreReport::created).sum();
    }

    public long totalUpdated() {
        return moduleReports.stream().mapToLong(RestoreReport::updated).sum();
    }

    public long totalSkipped() {
        return moduleReports.stream().mapToLong(RestoreReport::skipped).sum();
    }

    public boolean hasErrors() {
        return moduleReports.stream().anyMatch(r -> !r.errors().isEmpty());
    }
}
