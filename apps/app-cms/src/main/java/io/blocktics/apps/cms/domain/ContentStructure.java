package io.blocktics.apps.cms.domain;

import io.blocktics.platform.persistence.BaseEntity;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Estructura de Contenido Web.
 * Define el esquema de campos de entrada en formato JSON (construido con drag & drop).
 * Una estructura puede tener múltiples plantillas de visualización ({@link ContentTemplate}).
 */
@Entity
@Table(name = "content_structures", indexes = {
    @Index(name = "idx_content_structures_instance", columnList = "instance_id"),
    @Index(name = "idx_content_structures_site", columnList = "site_id"),
    @Index(name = "idx_content_structures_code", columnList = "code"),
    @Index(name = "idx_content_structures_active", columnList = "is_active")
})
public class ContentStructure extends BaseEntity {

    @Column(name = "instance_id", nullable = false)
    private UUID instanceId;

    @Column(name = "site_id")
    private UUID siteId;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "code", nullable = false, length = 100)
    private String code;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "fields", nullable = false, columnDefinition = "jsonb")
    private List<Map<String, Object>> fields = new ArrayList<>();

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

    public List<Map<String, Object>> getFields() { return fields; }
    public void setFields(List<Map<String, Object>> fields) { this.fields = fields != null ? fields : new ArrayList<>(); }

    public Boolean getIsActive() { return isActive; }
    public void setIsActive(Boolean isActive) { this.isActive = isActive; }
}
