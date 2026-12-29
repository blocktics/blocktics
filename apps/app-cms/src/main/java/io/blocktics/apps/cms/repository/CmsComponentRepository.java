package io.blocktics.apps.cms.repository;

import io.blocktics.apps.cms.domain.CmsComponent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CmsComponentRepository extends JpaRepository<CmsComponent, UUID> {

    List<CmsComponent> findByInstanceIdOrderByNameAsc(UUID instanceId);
    Optional<CmsComponent> findByIdAndInstanceId(UUID id, UUID instanceId);
    boolean existsByIdAndInstanceId(UUID id, UUID instanceId);

    List<CmsComponent> findByInstanceIdAndEnabledTrueOrderByNameAsc(UUID instanceId);

    List<CmsComponent> findByInstanceIdAndTypeOrderByNameAsc(UUID instanceId, CmsComponent.ComponentType type);

    Optional<CmsComponent> findByCode(String code);

    boolean existsByCode(String code);
}
