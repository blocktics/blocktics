package io.blocktics.lifecycle.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "app_installations",
       uniqueConstraints = @UniqueConstraint(
           name = "uq_app_installations_instance_app",
           columnNames = {"instance_id", "app_name"}))
public class AppInstallation {

    public AppInstallation() {}

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "instance_id", nullable = false)
    private UUID instanceId;

    @Column(name = "app_name", nullable = false, length = 100)
    private String appName;

    @Column(name = "app_version", nullable = false, length = 50)
    private String appVersion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private AppStatus status = AppStatus.INSTALLED;

    @Column(name = "installed_at", nullable = false, updatable = false)
    private LocalDateTime installedAt;

    @Column(name = "enabled_at")
    private LocalDateTime enabledAt;

    @Column(name = "disabled_at")
    private LocalDateTime disabledAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "install_config", columnDefinition = "jsonb")
    private Map<String, Object> installConfig;

    @PrePersist
    protected void prePersist() {
        installedAt = LocalDateTime.now();
    }

    public void enable() {
        this.status = AppStatus.ENABLED;
        this.enabledAt = LocalDateTime.now();
        this.disabledAt = null;
    }

    public void disable() {
        this.status = AppStatus.DISABLED;
        this.disabledAt = LocalDateTime.now();
    }

    public void uninstall() {
        this.status = AppStatus.UNINSTALLED;
        this.disabledAt = LocalDateTime.now();
    }

    public boolean isEnabled() {
        return status == AppStatus.ENABLED;
    }

    public UUID getId() { return id; }
    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }
    public String getAppName() { return appName; }
    public void setAppName(String appName) { this.appName = appName; }
    public String getAppVersion() { return appVersion; }
    public void setAppVersion(String appVersion) { this.appVersion = appVersion; }
    public AppStatus getStatus() { return status; }
    public void setStatus(AppStatus status) { this.status = status; }
    public LocalDateTime getInstalledAt() { return installedAt; }
    public LocalDateTime getEnabledAt() { return enabledAt; }
    public LocalDateTime getDisabledAt() { return disabledAt; }
    public Map<String, Object> getInstallConfig() { return installConfig; }
    public void setInstallConfig(Map<String, Object> installConfig) { this.installConfig = installConfig; }

    public enum AppStatus {
        INSTALLED, ENABLED, DISABLED, UNINSTALLED, ERROR
    }
}
