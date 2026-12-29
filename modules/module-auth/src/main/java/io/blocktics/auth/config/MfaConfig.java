package io.blocktics.auth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties(prefix = "blocktics.security.mfa")
public class MfaConfig {

    private boolean enabled = true;
    private boolean forceAdminMfa = true;
    private String[] forcedRoles = {"ADMIN", "SUPER_ADMIN"};
    private int gracePeriodDays = 7;
    private boolean allowGracePeriodLogin = true;
    /** El login por API pide MFA en los mismos casos que el panel. */
    private boolean enforceApi = true;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public boolean isForceAdminMfa() { return forceAdminMfa; }
    public void setForceAdminMfa(boolean forceAdminMfa) { this.forceAdminMfa = forceAdminMfa; }
    public String[] getForcedRoles() { return forcedRoles; }
    public void setForcedRoles(String[] forcedRoles) { this.forcedRoles = forcedRoles; }
    public int getGracePeriodDays() { return gracePeriodDays; }
    public void setGracePeriodDays(int gracePeriodDays) { this.gracePeriodDays = gracePeriodDays; }
    public boolean isEnforceApi() { return enforceApi; }
    public void setEnforceApi(boolean enforceApi) { this.enforceApi = enforceApi; }
    public boolean isAllowGracePeriodLogin() { return allowGracePeriodLogin; }
    public void setAllowGracePeriodLogin(boolean allowGracePeriodLogin) { this.allowGracePeriodLogin = allowGracePeriodLogin; }
}
