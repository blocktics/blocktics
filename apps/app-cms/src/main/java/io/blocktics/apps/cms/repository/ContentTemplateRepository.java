package io.blocktics.apps.cms.repository;

import io.blocktics.apps.cms.domain.ContentTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ContentTemplateRepository extends JpaRepository<ContentTemplate, UUID> {

    List<ContentTemplate> findByInstanceIdOrderByNameAsc(UUID instanceId);

    List<ContentTemplate> findByInstanceIdAndSiteIdIsNullOrderByIsDefaultDescNameAsc(UUID instanceId);

    List<ContentTemplate> findByInstanceIdAndSiteIdIsNullAndStructureIdOrderByIsDefaultDescNameAsc(UUID instanceId, UUID structureId);

    @Query("""
        SELECT t FROM ContentTemplate t
        WHERE t.instanceId = :instanceId
          AND (t.siteId IS NULL OR t.siteId = :siteId)
          AND (:structureId IS NULL OR t.structureId = :structureId)
        ORDER BY CASE WHEN t.siteId = :siteId THEN 0 ELSE 1 END, t.isDefault DESC, t.name ASC
        """)
    List<ContentTemplate> findForSiteIncludingGlobal(@Param("instanceId") UUID instanceId,
                                                     @Param("siteId") UUID siteId,
                                                     @Param("structureId") UUID structureId);

    List<ContentTemplate> findByInstanceIdAndStructureIdOrderByIsDefaultDescNameAsc(UUID instanceId, UUID structureId);

    List<ContentTemplate> findByInstanceIdAndStructureIdAndIsActiveTrueOrderByIsDefaultDescNameAsc(UUID instanceId, UUID structureId);

    Optional<ContentTemplate> findByIdAndInstanceId(UUID id, UUID instanceId);

    boolean existsByInstanceIdAndCode(UUID instanceId, String code);

    long countByStructureIdAndInstanceId(UUID structureId, UUID instanceId);

    @Query("""
        SELECT t FROM ContentTemplate t
        WHERE t.instanceId = :instanceId
          AND t.structureId = :structureId
          AND t.isActive = true
          AND (t.siteId IS NULL OR t.siteId = :siteId)
        ORDER BY t.isDefault DESC, t.name ASC
        """)
    List<ContentTemplate> findActiveForStructureAndSite(@Param("instanceId") UUID instanceId,
                                                        @Param("structureId") UUID structureId,
                                                        @Param("siteId") UUID siteId);

    @Query("""
        SELECT t FROM ContentTemplate t
        WHERE t.instanceId = :instanceId
          AND t.structureId = :structureId
          AND t.isActive = true
          AND t.isDefault = true
          AND (t.siteId = :siteId OR t.siteId IS NULL)
        ORDER BY CASE WHEN t.siteId = :siteId THEN 0 ELSE 1 END
        """)
    List<ContentTemplate> findDefaultForStructure(@Param("instanceId") UUID instanceId,
                                                  @Param("structureId") UUID structureId,
                                                  @Param("siteId") UUID siteId);
}
