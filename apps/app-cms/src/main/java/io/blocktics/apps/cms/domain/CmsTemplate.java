package io.blocktics.apps.cms.domain;

import io.blocktics.platform.persistence.BaseEntity;
import jakarta.persistence.*;

import java.util.UUID;

/**
 * Plantilla declarativa en JSON (de Página o de Sitio).
 * Mapeada sobre la tabla existente `templates` (V1__Initial_schema.sql).
 */
@Entity
@Table(name = "templates", indexes = {
    @Index(name = "idx_templates_instance", columnList = "instance_id"),
    @Index(name = "idx_templates_site", columnList = "site_id"),
    @Index(name = "idx_templates_type", columnList = "type"),
    @Index(name = "idx_templates_active", columnList = "is_active")
})
public class CmsTemplate extends BaseEntity {

    @Column(name = "instance_id")
    private UUID instanceId;

    @Column(name = "site_id")
    private UUID siteId;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "code", nullable = false, length = 100)
    private String code;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "type", nullable = false, length = 50)
    @Enumerated(EnumType.STRING)
    private TemplateType type = TemplateType.PAGE;

    @Column(name = "content", nullable = false, columnDefinition = "TEXT")
    private String content;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }

    public UUID getSiteId() { return siteId; }
    public void setSiteId(UUID siteId) { this.siteId = siteId; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public TemplateType getType() { return type; }
    public void setType(TemplateType type) { this.type = type; }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }

    public Boolean getIsActive() { return isActive; }
    public void setIsActive(Boolean isActive) { this.isActive = isActive; }

    public enum TemplateType {
        PAGE,
        SITE
    }
}
