package io.blocktics.apps.cms.domain;

import io.blocktics.platform.persistence.BaseEntity;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "page_types", indexes = {
    @Index(name = "idx_page_types_instance", columnList = "instance_id"),
    @Index(name = "idx_page_types_code", columnList = "code"),
    @Index(name = "idx_page_types_active", columnList = "is_active")
})
public class PageType extends BaseEntity {

    @Column(name = "instance_id")
    private UUID instanceId; // NULL = global

    @Column(name = "code", nullable = false, length = 100)
    private String code;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "icon", length = 100)
    private String icon;

    @Column(name = "default_structure_id")
    private UUID defaultStructureId;

    @Column(name = "default_template_id")
    private UUID defaultTemplateId;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "config", columnDefinition = "jsonb")
    private Map<String, Object> config;

    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getIcon() { return icon; }
    public void setIcon(String icon) { this.icon = icon; }

    public UUID getDefaultStructureId() { return defaultStructureId; }
    public void setDefaultStructureId(UUID defaultStructureId) { this.defaultStructureId = defaultStructureId; }

    public UUID getDefaultTemplateId() { return defaultTemplateId; }
    public void setDefaultTemplateId(UUID defaultTemplateId) { this.defaultTemplateId = defaultTemplateId; }

    public Boolean getIsActive() { return isActive; }
    public void setIsActive(Boolean isActive) { this.isActive = isActive; }

    public Map<String, Object> getConfig() { return config; }
    public void setConfig(Map<String, Object> config) { this.config = config; }
}
