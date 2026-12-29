package io.blocktics.auth.domain;

import jakarta.persistence.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "trusted_devices")
public class TrustedDevice {

    public TrustedDevice() {}

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private UUID id;
        private UUID userId;
        private String deviceFingerprint;
        private String deviceName;
        private String userAgent;
        private String ipAddress;
        private Boolean trusted = false;
        private LocalDateTime trustExpiresAt;
        private LocalDateTime firstLoginAt;
        private LocalDateTime lastLoginAt;
        private Integer loginCount = 0;
        private Integer riskScore = 0;

        public Builder id(UUID id) { this.id = id; return this; }
        public Builder userId(UUID userId) { this.userId = userId; return this; }
        public Builder deviceFingerprint(String deviceFingerprint) { this.deviceFingerprint = deviceFingerprint; return this; }
        public Builder deviceName(String deviceName) { this.deviceName = deviceName; return this; }
        public Builder userAgent(String userAgent) { this.userAgent = userAgent; return this; }
        public Builder ipAddress(String ipAddress) { this.ipAddress = ipAddress; return this; }
        public Builder trusted(Boolean trusted) { this.trusted = trusted; return this; }
        public Builder trustExpiresAt(LocalDateTime trustExpiresAt) { this.trustExpiresAt = trustExpiresAt; return this; }
        public Builder firstLoginAt(LocalDateTime firstLoginAt) { this.firstLoginAt = firstLoginAt; return this; }
        public Builder lastLoginAt(LocalDateTime lastLoginAt) { this.lastLoginAt = lastLoginAt; return this; }
        public Builder loginCount(Integer loginCount) { this.loginCount = loginCount; return this; }
        public Builder riskScore(Integer riskScore) { this.riskScore = riskScore; return this; }

        public TrustedDevice build() {
            TrustedDevice d = new TrustedDevice();
            d.id = this.id;
            d.userId = this.userId;
            d.deviceFingerprint = this.deviceFingerprint;
            d.deviceName = this.deviceName;
            d.userAgent = this.userAgent;
            d.ipAddress = this.ipAddress;
            d.trusted = this.trusted;
            d.trustExpiresAt = this.trustExpiresAt;
            d.firstLoginAt = this.firstLoginAt;
            d.lastLoginAt = this.lastLoginAt;
            d.loginCount = this.loginCount;
            d.riskScore = this.riskScore;
            return d;
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "device_fingerprint", nullable = false)
    private String deviceFingerprint;

    @Column(name = "device_name")
    private String deviceName;

    @Column(name = "user_agent")
    private String userAgent;

    @Column(name = "ip_address", nullable = false)
    private String ipAddress;

    @Column(nullable = false)
    private Boolean trusted = false;

    @Column(name = "trust_expires_at")
    private LocalDateTime trustExpiresAt;

    @Column(name = "first_login_at", nullable = false)
    private LocalDateTime firstLoginAt;

    @Column(name = "last_login_at", nullable = false)
    private LocalDateTime lastLoginAt;

    @Column(name = "login_count", nullable = false)
    private Integer loginCount = 0;

    @Column(name = "risk_score", nullable = false)
    private Integer riskScore = 0;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public String getDeviceFingerprint() { return deviceFingerprint; }
    public void setDeviceFingerprint(String deviceFingerprint) { this.deviceFingerprint = deviceFingerprint; }
    public String getDeviceName() { return deviceName; }
    public void setDeviceName(String deviceName) { this.deviceName = deviceName; }
    public String getUserAgent() { return userAgent; }
    public void setUserAgent(String userAgent) { this.userAgent = userAgent; }
    public String getIpAddress() { return ipAddress; }
    public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }
    public Boolean getTrusted() { return trusted; }
    public void setTrusted(Boolean trusted) { this.trusted = trusted; }
    public LocalDateTime getTrustExpiresAt() { return trustExpiresAt; }
    public void setTrustExpiresAt(LocalDateTime trustExpiresAt) { this.trustExpiresAt = trustExpiresAt; }
    public LocalDateTime getFirstLoginAt() { return firstLoginAt; }
    public void setFirstLoginAt(LocalDateTime firstLoginAt) { this.firstLoginAt = firstLoginAt; }
    public LocalDateTime getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(LocalDateTime lastLoginAt) { this.lastLoginAt = lastLoginAt; }
    public Integer getLoginCount() { return loginCount; }
    public void setLoginCount(Integer loginCount) { this.loginCount = loginCount; }
    public Integer getRiskScore() { return riskScore; }
    public void setRiskScore(Integer riskScore) { this.riskScore = riskScore; }

    public boolean isCurrentlyTrusted() {
        return trusted && (trustExpiresAt == null || LocalDateTime.now().isBefore(trustExpiresAt));
    }

    public void trust(int daysValid) {
        trusted = true;
        trustExpiresAt = LocalDateTime.now().plusDays(daysValid);
    }

    public void untrust() {
        trusted = false;
        trustExpiresAt = null;
        riskScore += 20;
    }

    public void recordSuccessfulLogin() {
        lastLoginAt = LocalDateTime.now();
        loginCount++;
        if (riskScore > 0) {
            riskScore = Math.max(0, riskScore - 5);
        }
    }

    public void recordSuspiciousActivity(int riskIncrease) {
        riskScore = Math.min(100, riskScore + riskIncrease);
        if (riskScore >= 80) {
            untrust();
        }
    }

    public long getDaysUntilTrustExpiry() {
        if (!trusted || trustExpiresAt == null) return 0;
        return java.time.Duration.between(LocalDateTime.now(), trustExpiresAt).toDays();
    }

    public boolean requiresMfa() {
        if (!isCurrentlyTrusted()) return true;
        return riskScore >= 50;
    }

    public String generateDeviceName() {
        if (deviceName != null && !deviceName.isEmpty()) return deviceName;

        StringBuilder name = new StringBuilder();
        if (userAgent != null) {
            if (userAgent.contains("Windows")) name.append("Windows");
            else if (userAgent.contains("Mac")) name.append("macOS");
            else if (userAgent.contains("Linux")) name.append("Linux");
            else if (userAgent.contains("Android")) name.append("Android");
            else if (userAgent.contains("iPhone") || userAgent.contains("iPad")) name.append("iOS");
            else name.append("Unknown OS");

            if (userAgent.contains("Chrome")) name.append(" - Chrome");
            else if (userAgent.contains("Firefox")) name.append(" - Firefox");
            else if (userAgent.contains("Safari")) name.append(" - Safari");
            else if (userAgent.contains("Edge")) name.append(" - Edge");
            else name.append(" - Browser");
        } else {
            name.append("Unknown Device");
        }
        return name.toString();
    }

    public int calculateTrustScore() {
        int score = 100;
        score -= riskScore;
        if (loginCount > 10) score += 10;
        else if (loginCount > 5) score += 5;
        if (!trusted) score -= 30;
        return Math.max(0, Math.min(100, score));
    }
}
