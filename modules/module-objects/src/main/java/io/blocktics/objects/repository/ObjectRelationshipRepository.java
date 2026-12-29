package io.blocktics.objects.repository;

import io.blocktics.objects.domain.ObjectRelationship;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ObjectRelationshipRepository extends JpaRepository<ObjectRelationship, UUID> {

    List<ObjectRelationship> findByInstanceIdAndSourceObjectIdOrderByLabelAsc(UUID instanceId, UUID sourceObjectId);

    List<ObjectRelationship> findByInstanceIdAndTargetObjectIdOrderByLabelAsc(UUID instanceId, UUID targetObjectId);

    Optional<ObjectRelationship> findByIdAndInstanceId(UUID id, UUID instanceId);

    boolean existsBySourceObjectIdAndName(UUID sourceObjectId, String name);

    long countBySourceObjectIdAndInstanceId(UUID sourceObjectId, UUID instanceId);

    long countByTargetObjectIdAndInstanceId(UUID targetObjectId, UUID instanceId);
}
