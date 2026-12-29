package io.blocktics.auth.domain;

import jakarta.persistence.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "user_sessions")
public class UserSession {

    public UserSession() {}

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private UUID id;
        private String sessionToken;
        private UUID userId;
        private String username;
        private String userAgent;
        private String ipAddress;
        private String deviceFingerprint;
        private LocalDateTime createdAt;
        private LocalDateTime lastActivityAt;
        private LocalDateTime expiresAt;
        private Boolean active = true;
        private LocalDateTime terminatedAt;
        private String terminationReason;

        public Builder id(UUID id) { this.id = id; return this; }
        public Builder sessionToken(String sessionToken) { this.sessionToken = sessionToken; return this; }
        public Builder userId(UUID userId) { this.userId = userId; return this; }
        public Builder username(String username) { this.username = username; return this; }
        public Builder userAgent(String userAgent) { this.userAgent = userAgent; return this; }
        public Builder ipAddress(String ipAddress) { this.ipAddress = ipAddress; return this; }
        public Builder deviceFingerprint(String deviceFingerprint) { this.deviceFingerprint = deviceFingerprint; return this; }
        public Builder createdAt(LocalDateTime createdAt) { this.createdAt = createdAt; return this; }
        public Builder lastActivityAt(LocalDateTime lastActivityAt) { this.lastActivityAt = lastActivityAt; return this; }
        public Builder expiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; return this; }
        public Builder active(Boolean active) { this.active = active; return this; }
        public Builder terminatedAt(LocalDateTime terminatedAt) { this.terminatedAt = terminatedAt; return this; }
        public Builder terminationReason(String terminationReason) { this.terminationReason = terminationReason; return this; }

        public UserSession build() {
            UserSession s = new UserSession();
            s.id = this.id;
            s.sessionToken = this.sessionToken;
            s.userId = this.userId;
            s.username = this.username;
            s.userAgent = this.userAgent;
            s.ipAddress = this.ipAddress;
            s.deviceFingerprint = this.deviceFingerprint;
            s.createdAt = this.createdAt;
            s.lastActivityAt = this.lastActivityAt;
            s.expiresAt = this.expiresAt;
            s.active = this.active;
            s.terminatedAt = this.terminatedAt;
            s.terminationReason = this.terminationReason;
            return s;
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "session_token", nullable = false, unique = true)
    private String sessionToken;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "username", nullable = false)
    private String username;

    @Column(name = "user_agent")
    private String userAgent;

    @Column(name = "ip_address", nullable = false)
    private String ipAddress;

    @Column(name = "device_fingerprint")
    private String deviceFingerprint;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "last_activity_at", nullable = false)
    private LocalDateTime lastActivityAt;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(nullable = false)
    private Boolean active = true;

    @Column(name = "terminated_at")
    private LocalDateTime terminatedAt;

    @Column(name = "termination_reason")
    private String terminationReason;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public String getSessionToken() { return sessionToken; }
    public void setSessionToken(String sessionToken) { this.sessionToken = sessionToken; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getUserAgent() { return userAgent; }
    public void setUserAgent(String userAgent) { this.userAgent = userAgent; }
    public String getIpAddress() { return ipAddress; }
    public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }
    public String getDeviceFingerprint() { return deviceFingerprint; }
    public void setDeviceFingerprint(String deviceFingerprint) { this.deviceFingerprint = deviceFingerprint; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getLastActivityAt() { return lastActivityAt; }
    public void setLastActivityAt(LocalDateTime lastActivityAt) { this.lastActivityAt = lastActivityAt; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
    public Boolean getActive() { return active; }
    public void setActive(Boolean active) { this.active = active; }
    public LocalDateTime getTerminatedAt() { return terminatedAt; }
    public void setTerminatedAt(LocalDateTime terminatedAt) { this.terminatedAt = terminatedAt; }
    public String getTerminationReason() { return terminationReason; }
    public void setTerminationReason(String terminationReason) { this.terminationReason = terminationReason; }

    public boolean isActive() {
        return active && !isExpired() && terminatedAt == null;
    }

    public boolean isExpired() {
        return LocalDateTime.now().isAfter(expiresAt);
    }

    public void updateActivity() {
        lastActivityAt = LocalDateTime.now();
    }

    public void extendExpiration(long minutes) {
        expiresAt = LocalDateTime.now().plusMinutes(minutes);
        updateActivity();
    }

    public void terminate(String reason) {
        active = false;
        terminatedAt = LocalDateTime.now();
        terminationReason = reason;
    }

    public long getMinutesUntilExpiration() {
        if (isExpired()) return 0;
        return java.time.Duration.between(LocalDateTime.now(), expiresAt).toMinutes();
    }

    public long getMinutesSinceLastActivity() {
        return java.time.Duration.between(lastActivityAt, LocalDateTime.now()).toMinutes();
    }

    public boolean isInactive(long maxInactiveMinutes) {
        return getMinutesSinceLastActivity() > maxInactiveMinutes;
    }

    public static String generateDeviceFingerprint(String userAgent, String ipAddress) {
        if (userAgent == null || ipAddress == null) return null;
        try {
            String combined = userAgent + "|" + ipAddress;
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(combined.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.Base64.getEncoder().encodeToString(hash).substring(0, 16);
        } catch (Exception e) {
            return null;
        }
    }
}
