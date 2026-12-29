package io.blocktics.objects.repository;

import io.blocktics.objects.domain.ObjectDefinition;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ObjectDefinitionRepository extends JpaRepository<ObjectDefinition, UUID> {

    List<ObjectDefinition> findByInstanceIdOrderByNameAsc(UUID instanceId);

    List<ObjectDefinition> findByInstanceIdAndStatusOrderByNameAsc(UUID instanceId, ObjectDefinition.ObjectStatus status);

    Optional<ObjectDefinition> findByIdAndInstanceId(UUID id, UUID instanceId);

    Optional<ObjectDefinition> findByInstanceIdAndCode(UUID instanceId, String code);

    boolean existsByInstanceIdAndCode(UUID instanceId, String code);
}
