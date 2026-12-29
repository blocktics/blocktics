package io.blocktics.apps.cms.repository;

import io.blocktics.apps.cms.domain.CmsDisplayTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CmsDisplayTemplateRepository extends JpaRepository<CmsDisplayTemplate, UUID> {

    List<CmsDisplayTemplate> findByInstanceIdOrderByWidgetCodeAscNameAsc(UUID instanceId);

    List<CmsDisplayTemplate> findByInstanceIdAndWidgetCodeOrderByNameAsc(UUID instanceId, String widgetCode);

    Optional<CmsDisplayTemplate> findByIdAndInstanceId(UUID id, UUID instanceId);

    boolean existsByInstanceIdAndCode(UUID instanceId, String code);

    @Query("""
        SELECT t FROM CmsDisplayTemplate t
        WHERE t.instanceId = :instanceId
          AND t.isActive = true
          AND (:widgetCode IS NULL OR t.widgetCode = :widgetCode)
          AND (t.siteId IS NULL OR t.siteId = :siteId)
        ORDER BY t.widgetCode ASC, t.isDefault DESC, t.name ASC
        """)
    List<CmsDisplayTemplate> findActiveForSiteIncludingGlobal(@Param("instanceId") UUID instanceId,
                                                              @Param("siteId") UUID siteId,
                                                              @Param("widgetCode") String widgetCode);

    @Query("""
        SELECT t FROM CmsDisplayTemplate t
        WHERE t.instanceId = :instanceId
          AND t.widgetCode = :widgetCode
          AND t.isActive = true
          AND t.isDefault = true
          AND (t.siteId = :siteId OR t.siteId IS NULL)
        ORDER BY CASE WHEN t.siteId = :siteId THEN 0 ELSE 1 END
        """)
    List<CmsDisplayTemplate> findDefaultForWidget(@Param("instanceId") UUID instanceId,
                                                  @Param("siteId") UUID siteId,
                                                  @Param("widgetCode") String widgetCode);
}
