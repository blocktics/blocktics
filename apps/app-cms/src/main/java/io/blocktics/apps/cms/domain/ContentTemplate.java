package io.blocktics.apps.cms.domain;

import io.blocktics.platform.persistence.BaseEntity;
import jakarta.persistence.*;

import java.util.UUID;

/**
 * Plantilla de visualización para un Contenido Web.
 * Define cómo se renderizan los datos capturados según una {@link ContentStructure}.
 * Relación: muchas plantillas pueden asociarse a una estructura; cada plantilla
 * pertenece obligatoriamente a una única estructura ({@code structureId} NOT NULL).
 */
@Entity
@Table(name = "content_templates", indexes = {
    @Index(name = "idx_content_templates_instance_structure", columnList = "instance_id, structure_id"),
    @Index(name = "idx_content_templates_structure", columnList = "structure_id"),
    @Index(name = "idx_content_templates_site", columnList = "site_id")
})
public class ContentTemplate extends BaseEntity {

    @Column(name = "instance_id", nullable = false)
    private UUID instanceId;

    @Column(name = "site_id")
    private UUID siteId;

    @Column(name = "structure_id", nullable = false)
    private UUID structureId;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "code", nullable = false, length = 100)
    private String code;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "template_body", nullable = false, columnDefinition = "TEXT")
    private String templateBody;

    @Column(name = "is_default", nullable = false)
    private Boolean isDefault = false;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }

    public UUID getSiteId() { return siteId; }
    public void setSiteId(UUID siteId) { this.siteId = siteId; }

    public UUID getStructureId() { return structureId; }
    public void setStructureId(UUID structureId) { this.structureId = structureId; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getTemplateBody() { return templateBody; }
    public void setTemplateBody(String templateBody) { this.templateBody = templateBody; }

    public Boolean getIsDefault() { return isDefault; }
    public void setIsDefault(Boolean isDefault) { this.isDefault = isDefault; }

    public Boolean getIsActive() { return isActive; }
    public void setIsActive(Boolean isActive) { this.isActive = isActive; }
}
