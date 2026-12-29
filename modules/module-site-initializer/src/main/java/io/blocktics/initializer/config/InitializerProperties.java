package io.blocktics.initializer.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Propiedades de configuración para inicialización automatizada (modo headless)
 * y carga de blueprints declarativos desde {@code BLOCKTICS_INITIALIZER_DIR}.
 *
 * Ejemplo en Docker Compose / .env:
 * <pre>
 *   BLOCKTICS_INITIALIZER_HEADLESS=true
 *   BLOCKTICS_INITIALIZER_DIR=/app/initializer
 *   BLOCKTICS_INITIALIZER_DOMAIN=clinica.example.com
 *   BLOCKTICS_INITIALIZER_ADMIN_USERNAME=admin
 *   BLOCKTICS_INITIALIZER_ADMIN_EMAIL=admin@clinica.example.com
 *   BLOCKTICS_INITIALIZER_ADMIN_PASSWORD=...
 * </pre>
 */
@Component
@ConfigurationProperties(prefix = "blocktics.initializer")
public class InitializerProperties {

    private boolean headless = false;
    private String dir;
    private String blueprintId;
    private String siteName;
    private String organizationName;
    private String domain;
    private String description;
    private String locale;
    private String timezone;
    private Boolean loadDemoData;
    private List<String> apps = new ArrayList<>();
    private String adminUsername;
    private String adminEmail;
    private String adminPassword;

    public boolean isHeadless() { return headless; }
    public void setHeadless(boolean headless) { this.headless = headless; }

    public String getDir() { return dir; }
    public void setDir(String dir) { this.dir = dir; }

    public String getBlueprintId() { return blueprintId; }
    public void setBlueprintId(String blueprintId) { this.blueprintId = blueprintId; }

    public String getSiteName() { return siteName; }
    public void setSiteName(String siteName) { this.siteName = siteName; }

    public String getOrganizationName() { return organizationName; }
    public void setOrganizationName(String organizationName) { this.organizationName = organizationName; }

    public String getDomain() { return domain; }
    public void setDomain(String domain) { this.domain = domain; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getLocale() { return locale; }
    public void setLocale(String locale) { this.locale = locale; }

    public String getTimezone() { return timezone; }
    public void setTimezone(String timezone) { this.timezone = timezone; }

    public Boolean getLoadDemoData() { return loadDemoData; }
    public void setLoadDemoData(Boolean loadDemoData) { this.loadDemoData = loadDemoData; }

    public List<String> getApps() { return apps; }
    public void setApps(List<String> apps) {
        this.apps = apps != null ? new ArrayList<>(apps) : new ArrayList<>();
    }

    public String getAdminUsername() { return adminUsername; }
    public void setAdminUsername(String adminUsername) { this.adminUsername = adminUsername; }

    public String getAdminEmail() { return adminEmail; }
    public void setAdminEmail(String adminEmail) { this.adminEmail = adminEmail; }

    public String getAdminPassword() { return adminPassword; }
    public void setAdminPassword(String adminPassword) { this.adminPassword = adminPassword; }
}
