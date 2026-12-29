package io.blocktics.apps.cms.repository;

import io.blocktics.apps.cms.domain.PageType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface PageTypeRepository extends JpaRepository<PageType, UUID> {

    // Globales (instance_id IS NULL) + específicos de instancia
    @Query("SELECT pt FROM PageType pt WHERE (pt.instanceId IS NULL OR pt.instanceId = :instanceId) AND pt.isActive = true ORDER BY pt.name")
    List<PageType> findAvailableForInstance(@Param("instanceId") UUID instanceId);

    List<PageType> findByInstanceIdIsNullAndIsActiveTrue();
}
