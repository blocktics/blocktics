package io.blocktics.apps.cms.domain;

import io.blocktics.platform.persistence.BaseEntity;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "components", indexes = {
    @Index(name = "idx_components_instance",  columnList = "instance_id"),
    @Index(name = "idx_components_type",      columnList = "type"),
    @Index(name = "idx_components_enabled",   columnList = "is_enabled"),
    @Index(name = "idx_components_code",      columnList = "code"),
    @Index(name = "idx_components_category",  columnList = "category")
})
public class CmsComponent extends BaseEntity {

    @Column(name = "instance_id", nullable = false)
    private UUID instanceId;

    @Column(name = "code", nullable = false, length = 100, unique = true)
    private String code;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 50)
    private ComponentType type;

    @Column(name = "category", length = 100)
    private String category;

    @Column(name = "component_version", nullable = false, length = 50)
    private String componentVersion = "1.0.0";

    @Column(name = "is_enabled", nullable = false)
    private Boolean enabled = true;

    @Column(name = "is_required", nullable = false)
    private Boolean required = false;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "config", columnDefinition = "jsonb")
    private Map<String, Object> config;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "dependencies", columnDefinition = "jsonb")
    private Map<String, Object> dependencies;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", columnDefinition = "jsonb")
    private Map<String, Object> metadata;

    public void enable()  { this.enabled = true; }
    public void disable() { this.enabled = false; }

    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public ComponentType getType() { return type; }
    public void setType(ComponentType type) { this.type = type; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getComponentVersion() { return componentVersion; }
    public void setComponentVersion(String componentVersion) { this.componentVersion = componentVersion; }
    public Boolean isEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }
    public Boolean isRequired() { return required; }
    public void setRequired(Boolean required) { this.required = required; }
    public Map<String, Object> getConfig() { return config; }
    public void setConfig(Map<String, Object> config) { this.config = config; }
    public Map<String, Object> getDependencies() { return dependencies; }
    public void setDependencies(Map<String, Object> dependencies) { this.dependencies = dependencies; }
    public Map<String, Object> getMetadata() { return metadata; }
    public void setMetadata(Map<String, Object> metadata) { this.metadata = metadata; }

    public enum ComponentType {
        CORE_BASIC, CORE_OPTIONAL, MODULE
    }
}
