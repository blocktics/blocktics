package io.blocktics.objects.domain;

import io.blocktics.platform.persistence.BaseEntity;
import jakarta.persistence.*;

import java.util.UUID;

/**
 * Relación 1:N (FK física) o N:M (tabla puente física) entre dos {@link ObjectDefinition}.
 */
@Entity
@Table(name = "object_relationships", indexes = {
    @Index(name = "idx_object_relationships_source", columnList = "source_object_id"),
    @Index(name = "idx_object_relationships_target", columnList = "target_object_id")
})
public class ObjectRelationship extends BaseEntity {

    @Column(name = "instance_id", nullable = false)
    private UUID instanceId;

    @Column(name = "source_object_id", nullable = false)
    private UUID sourceObjectId;

    @Column(name = "target_object_id", nullable = false)
    private UUID targetObjectId;

    @Column(name = "name", nullable = false, length = 64)
    private String name;

    @Column(name = "label", nullable = false, length = 255)
    private String label;

    @Enumerated(EnumType.STRING)
    @Column(name = "relationship_type", nullable = false, length = 20)
    private RelationshipType relationshipType = RelationshipType.ONE_TO_MANY;

    @Column(name = "fk_column_name", length = 100)
    private String fkColumnName;

    @Column(name = "join_table_name", length = 100)
    private String joinTableName;

    @Column(name = "applied_to_db", nullable = false)
    private Boolean appliedToDb = false;

    public enum RelationshipType {
        ONE_TO_MANY,
        MANY_TO_MANY
    }

    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }

    public UUID getSourceObjectId() { return sourceObjectId; }
    public void setSourceObjectId(UUID sourceObjectId) { this.sourceObjectId = sourceObjectId; }

    public UUID getTargetObjectId() { return targetObjectId; }
    public void setTargetObjectId(UUID targetObjectId) { this.targetObjectId = targetObjectId; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }

    public RelationshipType getRelationshipType() { return relationshipType; }
    public void setRelationshipType(RelationshipType relationshipType) { this.relationshipType = relationshipType; }

    public String getFkColumnName() { return fkColumnName; }
    public void setFkColumnName(String fkColumnName) { this.fkColumnName = fkColumnName; }

    public String getJoinTableName() { return joinTableName; }
    public void setJoinTableName(String joinTableName) { this.joinTableName = joinTableName; }

    public Boolean getAppliedToDb() { return appliedToDb; }
    public void setAppliedToDb(Boolean appliedToDb) { this.appliedToDb = appliedToDb; }
}
