package io.blocktics.apps.cms.domain;

import io.blocktics.platform.persistence.BaseEntity;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "sites", indexes = {
    @Index(name = "idx_sites_organization", columnList = "organization_id"),
    @Index(name = "idx_sites_status", columnList = "status"),
    @Index(name = "idx_sites_domain", columnList = "domain"),
    @Index(name = "idx_sites_organization_code", columnList = "organization_id,code")
})
public class Site extends BaseEntity {

    @Column(name = "instance_id")
    private UUID instanceId;

    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "code", nullable = false, length = 100)
    private String code;

    @Column(name = "domain", length = 255)
    private String domain;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "theme_id")
    private UUID themeId;

    @Column(name = "locale", nullable = false, length = 10)
    private String locale = "es";

    @Column(name = "supported_locales", nullable = false, length = 255)
    private String supportedLocales = "es";

    @Column(name = "status", nullable = false, length = 50)
    @Enumerated(EnumType.STRING)
    private SiteStatus status = SiteStatus.ACTIVE;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "config", columnDefinition = "jsonb")
    private Map<String, Object> config;

    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }

    public UUID getOrganizationId() { return organizationId; }
    public void setOrganizationId(UUID organizationId) { this.organizationId = organizationId; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getDomain() { return domain; }
    public void setDomain(String domain) { this.domain = domain; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public UUID getThemeId() { return themeId; }
    public void setThemeId(UUID themeId) { this.themeId = themeId; }

    public String getLocale() { return locale; }
    public void setLocale(String locale) { this.locale = locale; }

    public String getSupportedLocales() { return supportedLocales; }
    public void setSupportedLocales(String supportedLocales) { this.supportedLocales = supportedLocales; }

    public List<String> supportedLocaleList() {
        String raw = (supportedLocales == null || supportedLocales.isBlank()) ? locale : supportedLocales;
        if (raw == null || raw.isBlank()) {
            return List.of("es");
        }
        List<String> list = Arrays.stream(raw.split("[,;\\s]+"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .toList();
        return list.isEmpty() ? List.of("es") : list;
    }

    public SiteStatus getStatus() { return status; }
    public void setStatus(SiteStatus status) { this.status = status; }

    public Map<String, Object> getConfig() { return config; }
    public void setConfig(Map<String, Object> config) { this.config = config; }

    public enum SiteStatus { ACTIVE, INACTIVE }
}
