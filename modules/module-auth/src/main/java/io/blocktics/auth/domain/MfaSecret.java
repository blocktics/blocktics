package io.blocktics.auth.domain;

import jakarta.persistence.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "mfa_secrets")
public class MfaSecret {

    public MfaSecret() {}

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private UUID id;
        private UUID userId;
        private String username;
        private String secretKey;
        private String backupCodes;
        private Boolean enabled = false;
        private LocalDateTime enrolledAt;
        private LocalDateTime lastUsedAt;
        private Integer failedAttempts = 0;
        private LocalDateTime lockedUntil;

        public Builder id(UUID id) { this.id = id; return this; }
        public Builder userId(UUID userId) { this.userId = userId; return this; }
        public Builder username(String username) { this.username = username; return this; }
        public Builder secretKey(String secretKey) { this.secretKey = secretKey; return this; }
        public Builder backupCodes(String backupCodes) { this.backupCodes = backupCodes; return this; }
        public Builder enabled(Boolean enabled) { this.enabled = enabled; return this; }
        public Builder enrolledAt(LocalDateTime enrolledAt) { this.enrolledAt = enrolledAt; return this; }
        public Builder lastUsedAt(LocalDateTime lastUsedAt) { this.lastUsedAt = lastUsedAt; return this; }
        public Builder failedAttempts(Integer failedAttempts) { this.failedAttempts = failedAttempts; return this; }
        public Builder lockedUntil(LocalDateTime lockedUntil) { this.lockedUntil = lockedUntil; return this; }

        public MfaSecret build() {
            MfaSecret m = new MfaSecret();
            m.id = this.id;
            m.userId = this.userId;
            m.username = this.username;
            m.secretKey = this.secretKey;
            m.backupCodes = this.backupCodes;
            m.enabled = this.enabled;
            m.enrolledAt = this.enrolledAt;
            m.lastUsedAt = this.lastUsedAt;
            m.failedAttempts = this.failedAttempts;
            m.lockedUntil = this.lockedUntil;
            return m;
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id", nullable = false, unique = true)
    private UUID userId;

    @Column(name = "username", nullable = false)
    private String username;

    @Column(name = "secret_key", nullable = false)
    private String secretKey;

    @Column(name = "backup_codes", columnDefinition = "TEXT")
    private String backupCodes;

    @Column(nullable = false)
    private Boolean enabled = false;

    @Column(name = "enrolled_at")
    private LocalDateTime enrolledAt;

    @Column(name = "last_used_at")
    private LocalDateTime lastUsedAt;

    @Column(name = "failed_attempts", nullable = false)
    private Integer failedAttempts = 0;

    @Column(name = "locked_until")
    private LocalDateTime lockedUntil;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getSecretKey() { return secretKey; }
    public void setSecretKey(String secretKey) { this.secretKey = secretKey; }
    public String getBackupCodes() { return backupCodes; }
    public void setBackupCodes(String backupCodes) { this.backupCodes = backupCodes; }
    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }
    public LocalDateTime getEnrolledAt() { return enrolledAt; }
    public void setEnrolledAt(LocalDateTime enrolledAt) { this.enrolledAt = enrolledAt; }
    public LocalDateTime getLastUsedAt() { return lastUsedAt; }
    public void setLastUsedAt(LocalDateTime lastUsedAt) { this.lastUsedAt = lastUsedAt; }
    public Integer getFailedAttempts() { return failedAttempts; }
    public void setFailedAttempts(Integer failedAttempts) { this.failedAttempts = failedAttempts; }
    public LocalDateTime getLockedUntil() { return lockedUntil; }
    public void setLockedUntil(LocalDateTime lockedUntil) { this.lockedUntil = lockedUntil; }

    public boolean isActive() {
        return enabled && !isLocked();
    }

    public boolean isLocked() {
        return lockedUntil != null && LocalDateTime.now().isBefore(lockedUntil);
    }

    public void recordSuccessfulUse() {
        lastUsedAt = LocalDateTime.now();
        failedAttempts = 0;
        lockedUntil = null;
    }

    public void recordFailedAttempt(int maxAttempts, int lockoutMinutes) {
        failedAttempts++;
        if (failedAttempts >= maxAttempts) {
            lockedUntil = LocalDateTime.now().plusMinutes(lockoutMinutes);
        }
    }

    public void enable() {
        enabled = true;
        enrolledAt = LocalDateTime.now();
    }

    public void disable() {
        enabled = false;
        secretKey = null;
        backupCodes = null;
        enrolledAt = null;
        lastUsedAt = null;
        failedAttempts = 0;
        lockedUntil = null;
    }

    public long getMinutesUntilUnlock() {
        if (!isLocked()) return 0;
        return java.time.Duration.between(LocalDateTime.now(), lockedUntil).toMinutes();
    }

    public static String generateBackupCodes() {
        StringBuilder codes = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            if (i > 0) codes.append(",");
            codes.append(java.util.UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        }
        return codes.toString();
    }

    public boolean useBackupCode(String code) {
        if (backupCodes == null || backupCodes.isEmpty()) return false;

        String[] codes = backupCodes.split(",");
        StringBuilder remaining = new StringBuilder();
        boolean found = false;

        for (String backupCode : codes) {
            if (backupCode.trim().equals(code.trim())) {
                found = true;
            } else {
                if (remaining.length() > 0) remaining.append(",");
                remaining.append(backupCode);
            }
        }

        if (found) {
            backupCodes = remaining.toString();
            recordSuccessfulUse();
        }
        return found;
    }

    public int getRemainingBackupCodes() {
        if (backupCodes == null || backupCodes.isEmpty()) return 0;
        return backupCodes.split(",").length;
    }
}
