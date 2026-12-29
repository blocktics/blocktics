package io.blocktics.apps.cms.dto;

import io.blocktics.apps.cms.domain.CmsComponent;

import java.util.Map;
import java.util.UUID;

public class CmsComponentDto {

    private UUID id;
    private UUID instanceId;
    private String code;
    private String name;
    private String description;
    private String type;
    private String category;
    private String componentVersion;
    private Boolean enabled;
    private Boolean required;
    private Map<String, Object> config;

    public CmsComponentDto() {}

    public static CmsComponentDto from(CmsComponent c) {
        CmsComponentDto dto = new CmsComponentDto();
        dto.id = c.getId();
        dto.instanceId = c.getInstanceId();
        dto.code = c.getCode();
        dto.name = c.getName();
        dto.description = c.getDescription();
        dto.type = c.getType() != null ? c.getType().name() : null;
        dto.category = c.getCategory();
        dto.componentVersion = c.getComponentVersion();
        dto.enabled = c.isEnabled();
        dto.required = c.isRequired();
        dto.config = c.getConfig();
        return dto;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getComponentVersion() { return componentVersion; }
    public void setComponentVersion(String componentVersion) { this.componentVersion = componentVersion; }
    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }
    public Boolean getRequired() { return required; }
    public void setRequired(Boolean required) { this.required = required; }
    public Map<String, Object> getConfig() { return config; }
    public void setConfig(Map<String, Object> config) { this.config = config; }
}
