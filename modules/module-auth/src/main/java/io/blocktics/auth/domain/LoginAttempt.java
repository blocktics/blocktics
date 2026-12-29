package io.blocktics.auth.domain;

import jakarta.persistence.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "login_attempts")
public class LoginAttempt {

    public LoginAttempt() {}

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private String username;
        private Integer attempts = 0;
        private LocalDateTime lastAttemptAt;
        private LocalDateTime lockoutUntil;
        private LocalDateTime firstAttemptAt;
        private Integer totalFailedAttempts = 0;
        private LocalDateTime lastSuccessfulLogin;

        public Builder username(String username) { this.username = username; return this; }
        public Builder attempts(Integer attempts) { this.attempts = attempts; return this; }
        public Builder lastAttemptAt(LocalDateTime lastAttemptAt) { this.lastAttemptAt = lastAttemptAt; return this; }
        public Builder lockoutUntil(LocalDateTime lockoutUntil) { this.lockoutUntil = lockoutUntil; return this; }
        public Builder firstAttemptAt(LocalDateTime firstAttemptAt) { this.firstAttemptAt = firstAttemptAt; return this; }
        public Builder totalFailedAttempts(Integer totalFailedAttempts) { this.totalFailedAttempts = totalFailedAttempts; return this; }
        public Builder lastSuccessfulLogin(LocalDateTime lastSuccessfulLogin) { this.lastSuccessfulLogin = lastSuccessfulLogin; return this; }

        public LoginAttempt build() {
            LoginAttempt la = new LoginAttempt();
            la.username = this.username;
            la.attempts = this.attempts;
            la.lastAttemptAt = this.lastAttemptAt;
            la.lockoutUntil = this.lockoutUntil;
            la.firstAttemptAt = this.firstAttemptAt;
            la.totalFailedAttempts = this.totalFailedAttempts;
            la.lastSuccessfulLogin = this.lastSuccessfulLogin;
            return la;
        }
    }

    @Id
    @Column(name = "username", nullable = false, unique = true)
    private String username;

    @Column(nullable = false)
    private Integer attempts = 0;

    @Column(name = "last_attempt_at", nullable = false)
    private LocalDateTime lastAttemptAt;

    @Column(name = "lockout_until")
    private LocalDateTime lockoutUntil;

    @Column(name = "first_attempt_at")
    private LocalDateTime firstAttemptAt;

    @Column(nullable = false)
    private Integer totalFailedAttempts = 0;

    @Column(name = "last_successful_login")
    private LocalDateTime lastSuccessfulLogin;

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public Integer getAttempts() { return attempts; }
    public void setAttempts(Integer attempts) { this.attempts = attempts; }
    public LocalDateTime getLastAttemptAt() { return lastAttemptAt; }
    public void setLastAttemptAt(LocalDateTime lastAttemptAt) { this.lastAttemptAt = lastAttemptAt; }
    public LocalDateTime getLockoutUntil() { return lockoutUntil; }
    public void setLockoutUntil(LocalDateTime lockoutUntil) { this.lockoutUntil = lockoutUntil; }
    public LocalDateTime getFirstAttemptAt() { return firstAttemptAt; }
    public void setFirstAttemptAt(LocalDateTime firstAttemptAt) { this.firstAttemptAt = firstAttemptAt; }
    public Integer getTotalFailedAttempts() { return totalFailedAttempts; }
    public void setTotalFailedAttempts(Integer totalFailedAttempts) { this.totalFailedAttempts = totalFailedAttempts; }
    public LocalDateTime getLastSuccessfulLogin() { return lastSuccessfulLogin; }
    public void setLastSuccessfulLogin(LocalDateTime lastSuccessfulLogin) { this.lastSuccessfulLogin = lastSuccessfulLogin; }

    public boolean isLocked() {
        return lockoutUntil != null && LocalDateTime.now().isBefore(lockoutUntil);
    }

    public void recordFailedAttempt(int maxAttempts, int lockoutMinutes) {
        attempts++;
        totalFailedAttempts++;
        lastAttemptAt = LocalDateTime.now();
        if (firstAttemptAt == null) firstAttemptAt = lastAttemptAt;
        if (attempts >= maxAttempts) {
            lockoutUntil = LocalDateTime.now().plusMinutes(lockoutMinutes);
        }
    }

    public void recordSuccessfulLogin() {
        attempts = 0;
        lastSuccessfulLogin = LocalDateTime.now();
        lastAttemptAt = lastSuccessfulLogin;
        lockoutUntil = null;
    }

    public long getMinutesUntilUnlock() {
        if (!isLocked()) return 0;
        return java.time.Duration.between(LocalDateTime.now(), lockoutUntil).toMinutes();
    }

    public boolean isLockExpired() {
        if (!isLocked()) return false;
        boolean expired = LocalDateTime.now().isAfter(lockoutUntil);
        if (expired) {
            lockoutUntil = null;
            attempts = 0;
        }
        return expired;
    }

    public long getMinutesSinceLastAttempt() {
        if (lastAttemptAt == null) return Long.MAX_VALUE;
        return java.time.Duration.between(lastAttemptAt, LocalDateTime.now()).toMinutes();
    }

    public boolean isBruteForceAttack(int threshold, int timeWindowMinutes) {
        if (firstAttemptAt == null || lastAttemptAt == null) return false;
        long timeWindow = java.time.Duration.between(firstAttemptAt, lastAttemptAt).toMinutes();
        return totalFailedAttempts >= threshold && timeWindow <= timeWindowMinutes;
    }
}
