package io.blocktics.apps.cms.repository;

import io.blocktics.apps.cms.domain.Content;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ContentRepository extends JpaRepository<Content, UUID> {

    List<Content> findByPageId(UUID pageId);
    List<Content> findByPageIdAndStatus(UUID pageId, Content.ContentStatus status);
    List<Content> findByPageIdOrderByOrderIndexAsc(UUID pageId);
    List<Content> findByInstanceIdAndArchivedFalseOrderByCreatedAtDesc(UUID instanceId);
    Optional<Content> findByIdAndInstanceId(UUID id, UUID instanceId);
    List<Content> findByPageIdAndInstanceIdOrderByOrderIndexAsc(UUID pageId, UUID instanceId);
    boolean existsByIdAndInstanceId(UUID id, UUID instanceId);
    List<Content> findByStructureId(UUID structureId);
    long countByStructureIdAndInstanceId(UUID structureId, UUID instanceId);
    long countByTemplateIdAndInstanceId(UUID templateId, UUID instanceId);

    long countByInstanceIdAndArchivedFalse(UUID instanceId);

    List<Content> findByPageIdAndStatusAndArchivedFalseOrderByOrderIndexAsc(UUID pageId, Content.ContentStatus status);
    List<Content> findByPageIdAndArchivedFalseOrderByOrderIndexAsc(UUID pageId);
    List<Content> findByInstanceIdAndStatusAndArchivedFalseOrderByOrderIndexAsc(UUID instanceId, Content.ContentStatus status);
    Optional<Content> findByInstanceIdAndSlugAndStatusAndArchivedFalse(UUID instanceId, String slug, Content.ContentStatus status);
    Optional<Content> findByInstanceIdAndSlugAndArchivedFalse(UUID instanceId, String slug);

    List<Content> findBySiteIdAndArchivedFalseOrderByOrderIndexAsc(UUID siteId);
    List<Content> findBySiteIdAndStatusAndArchivedFalseOrderByOrderIndexAsc(UUID siteId, Content.ContentStatus status);
    List<Content> findBySiteIdAndInstanceIdAndArchivedFalseOrderByOrderIndexAsc(UUID siteId, UUID instanceId);
    List<Content> findBySiteIdAndInstanceIdAndArchivedFalseOrderByCreatedAtDesc(UUID siteId, UUID instanceId);
    List<Content> findBySiteIdAndInstanceIdAndStatusAndArchivedFalseOrderByOrderIndexAsc(UUID siteId, UUID instanceId, Content.ContentStatus status);
    Optional<Content> findBySiteIdAndSlugAndArchivedFalse(UUID siteId, String slug);
    Optional<Content> findBySiteIdAndInstanceIdAndSlugAndArchivedFalse(UUID siteId, UUID instanceId, String slug);
    List<Content> findBySiteIdAndInstanceIdAndIdInAndArchivedFalse(UUID siteId, UUID instanceId, Collection<UUID> ids);

    // ── Ámbito Global (site_id IS NULL dentro de la misma instancia) ─────────
    List<Content> findByInstanceIdAndSiteIdIsNullAndArchivedFalseOrderByCreatedAtDesc(UUID instanceId);
    List<Content> findByInstanceIdAndSiteIdIsNullAndIdInAndArchivedFalse(UUID instanceId, Collection<UUID> ids);
    List<Content> findByInstanceIdAndSiteIdIsNullAndStatusAndArchivedFalseOrderByOrderIndexAsc(UUID instanceId, Content.ContentStatus status);

    @Query("SELECT c FROM Content c WHERE c.instanceId = :instanceId AND (c.siteId = :siteId OR c.siteId IS NULL) AND c.archived = false ORDER BY c.createdAt DESC")
    List<Content> findForSiteIncludingGlobal(@Param("siteId") UUID siteId, @Param("instanceId") UUID instanceId);
}
