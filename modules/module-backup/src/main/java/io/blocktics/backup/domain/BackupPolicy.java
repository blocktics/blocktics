package io.blocktics.backup.domain;

import io.blocktics.platform.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Política de respaldos programados y retención por instancia (ADR-0060).
 */
@Entity
@Table(name = "backup_policies")
public class BackupPolicy extends BaseEntity {

    @Column(name = "instance_id", nullable = false, unique = true)
    private UUID instanceId;

    @Column(name = "enabled", nullable = false)
    private boolean enabled = false;

    @Column(name = "cron_expression", nullable = false, length = 100)
    private String cronExpression = "0 0 3 * * *";

    @Column(name = "include_data", nullable = false)
    private boolean includeData = true;

    @Column(name = "include_media", nullable = false)
    private boolean includeMedia = false;

    @Column(name = "retain_daily", nullable = false)
    private int retainDaily = 7;

    @Column(name = "retain_weekly", nullable = false)
    private int retainWeekly = 4;

    @Column(name = "retain_monthly", nullable = false)
    private int retainMonthly = 3;

    @Column(name = "last_run_at")
    private Instant lastRunAt;

    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public String getCronExpression() { return cronExpression; }
    public void setCronExpression(String cronExpression) { this.cronExpression = cronExpression; }

    public boolean isIncludeData() { return includeData; }
    public void setIncludeData(boolean includeData) { this.includeData = includeData; }

    public boolean isIncludeMedia() { return includeMedia; }
    public void setIncludeMedia(boolean includeMedia) { this.includeMedia = includeMedia; }

    public int getRetainDaily() { return retainDaily; }
    public void setRetainDaily(int retainDaily) { this.retainDaily = retainDaily; }

    public int getRetainWeekly() { return retainWeekly; }
    public void setRetainWeekly(int retainWeekly) { this.retainWeekly = retainWeekly; }

    public int getRetainMonthly() { return retainMonthly; }
    public void setRetainMonthly(int retainMonthly) { this.retainMonthly = retainMonthly; }

    public Instant getLastRunAt() { return lastRunAt; }
    public void setLastRunAt(Instant lastRunAt) { this.lastRunAt = lastRunAt; }
}
