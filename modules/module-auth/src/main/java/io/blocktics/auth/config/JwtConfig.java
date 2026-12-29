package io.blocktics.auth.config;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/** Configuración no sensible del contrato JWT. El material criptográfico vive en SigningKeyStore. */
@Configuration
@ConfigurationProperties(prefix = "jwt")
public class JwtConfig {

    private String issuer;
    private String audience;
    private String activeKid;
    private Duration accessTtl = Duration.ofMinutes(15);
    private Duration refreshTtl = Duration.ofDays(7);
    private Duration deploymentWindow = Duration.ofHours(1);
    private long clockSkewSeconds = 30;
    /** Material exclusivamente público de claves anteriores, indexado por kid. */
    private Map<String, String> previousPublicKeys = new LinkedHashMap<>();

    @PostConstruct
    void validate() {
        if (issuer == null || issuer.isBlank() || audience == null || audience.isBlank()
                || activeKid == null || activeKid.isBlank()) {
            throw new IllegalStateException("issuer, audience y active-kid JWT son obligatorios");
        }
        if (!activeKid.matches("[A-Za-z0-9._-]{1,128}")) {
            throw new IllegalStateException("active-kid JWT inválido");
        }
        if (accessTtl == null || refreshTtl == null || accessTtl.isZero() || accessTtl.isNegative()
                || refreshTtl.compareTo(accessTtl) <= 0 || deploymentWindow == null
                || deploymentWindow.isNegative() || clockSkewSeconds < 0) {
            throw new IllegalStateException("TTL o clock skew JWT inválidos");
        }
    }

    public String getIssuer() { return issuer; }
    public void setIssuer(String issuer) { this.issuer = issuer; }
    public String getAudience() { return audience; }
    public void setAudience(String audience) { this.audience = audience; }
    public String getActiveKid() { return activeKid; }
    public void setActiveKid(String activeKid) { this.activeKid = activeKid; }
    public Duration getAccessTtl() { return accessTtl; }
    public void setAccessTtl(Duration accessTtl) { this.accessTtl = accessTtl; }
    public Duration getRefreshTtl() { return refreshTtl; }
    public void setRefreshTtl(Duration refreshTtl) { this.refreshTtl = refreshTtl; }
    public Duration getDeploymentWindow() { return deploymentWindow; }
    public void setDeploymentWindow(Duration deploymentWindow) { this.deploymentWindow = deploymentWindow; }
    public long getClockSkewSeconds() { return clockSkewSeconds; }
    public void setClockSkewSeconds(long clockSkewSeconds) { this.clockSkewSeconds = clockSkewSeconds; }
    public Map<String, String> getPreviousPublicKeys() { return previousPublicKeys; }
    public void setPreviousPublicKeys(Map<String, String> previousPublicKeys) {
        this.previousPublicKeys = previousPublicKeys == null ? new LinkedHashMap<>() : previousPublicKeys;
    }
}
