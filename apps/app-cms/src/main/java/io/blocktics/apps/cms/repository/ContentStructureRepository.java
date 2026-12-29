package io.blocktics.apps.cms.repository;

import io.blocktics.apps.cms.domain.ContentStructure;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ContentStructureRepository extends JpaRepository<ContentStructure, UUID> {

    List<ContentStructure> findByInstanceIdOrderByNameAsc(UUID instanceId);

    List<ContentStructure> findByInstanceIdAndIsActiveTrueOrderByNameAsc(UUID instanceId);

    List<ContentStructure> findByInstanceIdAndSiteIdIsNullOrderByNameAsc(UUID instanceId);

    List<ContentStructure> findByInstanceIdAndSiteIdIsNullAndIsActiveTrueOrderByNameAsc(UUID instanceId);

    @Query("""
        SELECT s FROM ContentStructure s
        WHERE s.instanceId = :instanceId
          AND (s.siteId IS NULL OR s.siteId = :siteId)
        ORDER BY CASE WHEN s.siteId = :siteId THEN 0 ELSE 1 END, s.name ASC
        """)
    List<ContentStructure> findForSiteIncludingGlobal(@Param("instanceId") UUID instanceId,
                                                      @Param("siteId") UUID siteId);

    Optional<ContentStructure> findByIdAndInstanceId(UUID id, UUID instanceId);

    Optional<ContentStructure> findByInstanceIdAndCode(UUID instanceId, String code);

    boolean existsByInstanceIdAndSiteIdIsNullAndCode(UUID instanceId, String code);

    boolean existsByInstanceIdAndSiteIdAndCode(UUID instanceId, UUID siteId, String code);

    @Query("""
        SELECT s FROM ContentStructure s
        WHERE s.instanceId = :instanceId
          AND s.isActive = true
          AND (s.siteId IS NULL OR s.siteId = :siteId)
        ORDER BY s.name ASC
        """)
    List<ContentStructure> findActiveForSiteIncludingGlobal(@Param("instanceId") UUID instanceId,
                                                            @Param("siteId") UUID siteId);
}
