package io.blocktics.apps.cms.repository;

import io.blocktics.apps.cms.domain.CmsMedia;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CmsMediaRepository extends JpaRepository<CmsMedia, UUID> {

    /** Medios del sitio más los compartidos (sin sitio), los más nuevos primero. */
    @Query("""
        SELECT m FROM CmsMedia m
        WHERE m.instanceId = :instanceId AND (m.siteId IS NULL OR m.siteId = :siteId)
        ORDER BY m.createdAt DESC
        """)
    List<CmsMedia> findForSite(@Param("instanceId") UUID instanceId, @Param("siteId") UUID siteId);

    @Query("""
        SELECT m FROM CmsMedia m
        WHERE m.instanceId = :instanceId
          AND (m.siteId IS NULL OR m.siteId = :siteId)
          AND m.mediaType = :mediaType
        ORDER BY m.createdAt DESC
        """)
    List<CmsMedia> findForSiteAndType(@Param("instanceId") UUID instanceId,
                                      @Param("siteId") UUID siteId,
                                      @Param("mediaType") CmsMedia.MediaType mediaType);

    List<CmsMedia> findByInstanceIdOrderByCreatedAtDesc(UUID instanceId);

    List<CmsMedia> findByInstanceIdAndMediaTypeOrderByCreatedAtDesc(UUID instanceId, CmsMedia.MediaType mediaType);

    List<CmsMedia> findByInstanceIdAndSiteIdOrderByCreatedAtDesc(UUID instanceId, UUID siteId);

    List<CmsMedia> findByInstanceIdAndSiteIdIsNullOrderByCreatedAtDesc(UUID instanceId);

    Optional<CmsMedia> findByInstanceIdAndSiteIdAndSourceKey(UUID instanceId, UUID siteId, String sourceKey);

    Optional<CmsMedia> findByInstanceIdAndSiteIdIsNullAndSourceKey(UUID instanceId, String sourceKey);

    Optional<CmsMedia> findByIdAndInstanceId(UUID id, UUID instanceId);

    Optional<CmsMedia> findByStoragePath(String storagePath);
}
