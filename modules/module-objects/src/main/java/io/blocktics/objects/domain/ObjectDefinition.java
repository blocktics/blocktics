package io.blocktics.objects.domain;

import io.blocktics.platform.persistence.BaseEntity;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Definición de un Objeto Dinámico de negocio (estilo Liferay Objects).
 * Actúa como catálogo maestro que mapea el nombre dado por el usuario ({@code name}, {@code code})
 * con su tabla física genérica e inmutable {@code obj_<tenant8>_<id12>} en PostgreSQL.
 */
@Entity
@Table(name = "object_definitions", indexes = {
    @Index(name = "idx_object_definitions_instance", columnList = "instance_id"),
    @Index(name = "idx_object_definitions_status", columnList = "instance_id, status")
})
public class ObjectDefinition extends BaseEntity {

    @Column(name = "instance_id", nullable = false)
    private UUID instanceId;

    @Column(name = "site_id")
    private UUID siteId;

    /**
     * {@code true}: cada registro pertenece a un sitio ({@code site_id} de la tabla física). Los widgets
     * públicos muestran solo los del sitio que se renderiza y el panel filtra por el sitio activo.
     * {@code false}: los registros son de toda la instancia.
     */
    @Column(name = "site_scoped", nullable = false)
    private boolean siteScoped = false;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "plural_name", nullable = false, length = 255)
    private String pluralName;

    @Column(name = "code", nullable = false, length = 64)
    private String code;

    @Column(name = "table_name", nullable = false, length = 100)
    private String tableName;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private ObjectStatus status = ObjectStatus.DRAFT;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "fields", nullable = false, columnDefinition = "jsonb")
    private List<Map<String, Object>> fields = new ArrayList<>();

    /** Vista de gestión en el panel ({@link io.blocktics.objects.view.AdminView}); vacía = tabla por defecto. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "admin_view", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> adminView = new LinkedHashMap<>();

    public Map<String, Object> getAdminView() { return adminView; }
    public void setAdminView(Map<String, Object> adminView) { this.adminView = adminView != null ? adminView : new LinkedHashMap<>(); }

    public enum ObjectStatus {
        DRAFT,
        PUBLISHED,
        ARCHIVED
    }

    public boolean isPublished() {
        return status == ObjectStatus.PUBLISHED;
    }

    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }

    public UUID getSiteId() { return siteId; }
    public void setSiteId(UUID siteId) { this.siteId = siteId; }

    public boolean isSiteScoped() { return siteScoped; }
    public void setSiteScoped(boolean siteScoped) { this.siteScoped = siteScoped; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getPluralName() { return pluralName; }
    public void setPluralName(String pluralName) { this.pluralName = pluralName; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getTableName() { return tableName; }
    public void setTableName(String tableName) { this.tableName = tableName; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public ObjectStatus getStatus() { return status; }
    public void setStatus(ObjectStatus status) { this.status = status; }

    public List<Map<String, Object>> getFields() { return fields; }
    public void setFields(List<Map<String, Object>> fields) { this.fields = fields != null ? fields : new ArrayList<>(); }
}
