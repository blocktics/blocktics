package io.blocktics.apps.cms.repository;

import io.blocktics.apps.cms.domain.CmsTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CmsTemplateRepository extends JpaRepository<CmsTemplate, UUID> {

    List<CmsTemplate> findByInstanceIdAndTypeOrderByNameAsc(UUID instanceId, CmsTemplate.TemplateType type);

    List<CmsTemplate> findByInstanceIdAndSiteIdIsNullAndTypeOrderByNameAsc(UUID instanceId, CmsTemplate.TemplateType type);

    List<CmsTemplate> findByInstanceIdAndTypeAndIsActiveTrueOrderByNameAsc(UUID instanceId, CmsTemplate.TemplateType type);

    @Query("SELECT t FROM CmsTemplate t WHERE t.instanceId = :instanceId AND t.type = :type AND (t.siteId IS NULL OR t.siteId = :siteId) ORDER BY t.siteId NULLS FIRST, t.name ASC")
    List<CmsTemplate> findForSiteIncludingGlobal(@Param("instanceId") UUID instanceId,
                                                 @Param("siteId") UUID siteId,
                                                 @Param("type") CmsTemplate.TemplateType type);

    @Query("SELECT t FROM CmsTemplate t WHERE t.instanceId = :instanceId AND t.type = :type AND t.isActive = true AND (t.siteId IS NULL OR t.siteId = :siteId) ORDER BY t.siteId NULLS FIRST, t.name ASC")
    List<CmsTemplate> findActiveForSiteIncludingGlobal(@Param("instanceId") UUID instanceId,
                                                       @Param("siteId") UUID siteId,
                                                       @Param("type") CmsTemplate.TemplateType type);

    Optional<CmsTemplate> findByIdAndInstanceId(UUID id, UUID instanceId);

    Optional<CmsTemplate> findByInstanceIdAndTypeAndCode(UUID instanceId, CmsTemplate.TemplateType type, String code);

    boolean existsByInstanceIdAndCode(UUID instanceId, String code);
}
