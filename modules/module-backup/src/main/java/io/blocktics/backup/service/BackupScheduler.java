package io.blocktics.backup.service;

import io.blocktics.backup.crypto.BackupKeyProvider;
import io.blocktics.backup.domain.BackupPolicy;
import io.blocktics.backup.domain.BackupSnapshot;
import io.blocktics.backup.repository.BackupPolicyRepository;
import io.blocktics.platform.backup.BackupCategory;
import io.blocktics.platform.backup.BackupScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Ejecutor programado de respaldos automáticos y limpieza de retención (ADR-0060 §4).
 */
@Component
public class BackupScheduler {

    private static final Logger log = LoggerFactory.getLogger(BackupScheduler.class);

    private final BackupPolicyRepository policyRepository;
    private final BackupOrchestratorService orchestrator;
    private final BackupKeyProvider keyProvider;

    public BackupScheduler(
            BackupPolicyRepository policyRepository,
            BackupOrchestratorService orchestrator,
            BackupKeyProvider keyProvider
    ) {
        this.policyRepository = policyRepository;
        this.orchestrator = orchestrator;
        this.keyProvider = keyProvider;
    }

    @Scheduled(cron = "${blocktics.backup.schedule-cron:0 0 3 * * *}")
    public void runScheduledBackups() {
        List<BackupPolicy> activePolicies = policyRepository.findByEnabledTrue();
        if (activePolicies.isEmpty()) {
            orchestrator.purgeExpiredSnapshots();
            return;
        }
        if (!keyProvider.isInstanceKeyConfigured()) {
            log.warn("Existen políticas de respaldo activas pero BLOCKTICS_BACKUP_KEY_FILE no está configurado.");
            return;
        }

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String tier = resolveTier(today);

        for (BackupPolicy policy : activePolicies) {
            try {
                Set<BackupCategory> categories = EnumSet.of(BackupCategory.CONFIG);
                if (policy.isIncludeData()) {
                    categories.add(BackupCategory.DATA);
                }
                if (policy.isIncludeMedia()) {
                    categories.add(BackupCategory.MEDIA);
                }
                BackupRequestDto request = new BackupRequestDto(
                        policy.getInstanceId(),
                        null,
                        BackupScope.INSTANCE,
                        categories,
                        Set.of(),
                        policy.isIncludeMedia(),
                        BackupSnapshot.KEY_MODE_INSTANCE_KEY,
                        tier,
                        null,
                        null
                );
                orchestrator.runBackupSync(request, null);
                policy.setLastRunAt(Instant.now());
                policyRepository.save(policy);

                orchestrator.enforceTierRetention(policy.getInstanceId(), BackupSnapshot.TIER_DAILY, policy.getRetainDaily());
                orchestrator.enforceTierRetention(policy.getInstanceId(), BackupSnapshot.TIER_WEEKLY, policy.getRetainWeekly());
                orchestrator.enforceTierRetention(policy.getInstanceId(), BackupSnapshot.TIER_MONTHLY, policy.getRetainMonthly());
            } catch (Exception e) {
                log.error("Error ejecutando respaldo programado para instancia {}: {}",
                        policy.getInstanceId(), e.getMessage());
            }
        }
        orchestrator.purgeExpiredSnapshots();
    }

    static String resolveTier(LocalDate date) {
        if (date.getDayOfMonth() == 1) {
            return BackupSnapshot.TIER_MONTHLY;
        }
        if (date.getDayOfWeek() == DayOfWeek.SUNDAY) {
            return BackupSnapshot.TIER_WEEKLY;
        }
        return BackupSnapshot.TIER_DAILY;
    }
}
