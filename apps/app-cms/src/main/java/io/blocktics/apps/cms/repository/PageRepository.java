package io.blocktics.apps.cms.repository;

import io.blocktics.apps.cms.domain.Page;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PageRepository extends JpaRepository<Page, UUID> {

    List<Page> findBySiteId(UUID siteId);
    List<Page> findBySiteIdAndStatus(UUID siteId, Page.PageStatus status);
    List<Page> findBySiteIdAndIsPublished(UUID siteId, Boolean isPublished);
    List<Page> findBySiteIdOrderByOrderIndexAscTitleAsc(UUID siteId);
    List<Page> findBySiteIdAndInstanceIdOrderByOrderIndexAscTitleAsc(UUID siteId, UUID instanceId);
    List<Page> findBySiteIdAndInstanceIdAndIsPublished(UUID siteId, UUID instanceId, Boolean isPublished);
    List<Page> findBySiteIdAndIsPublishedAndIsPublic(UUID siteId, Boolean isPublished, Boolean isPublic);
    List<Page> findBySiteIdAndInstanceIdAndIsPublishedAndIsPublic(UUID siteId, UUID instanceId, Boolean isPublished, Boolean isPublic);
    Optional<Page> findBySiteIdAndSlug(UUID siteId, String slug);
    Optional<Page> findBySiteIdAndInstanceIdAndSlug(UUID siteId, UUID instanceId, String slug);
    boolean existsBySiteIdAndSlug(UUID siteId, String slug);
    boolean existsBySiteIdAndSlugAndIdNot(UUID siteId, String slug, UUID id);
    List<Page> findByParentPageId(UUID parentPageId);
    List<Page> findByPageTypeId(UUID pageTypeId);
    List<Page> findByInstanceIdOrderByOrderIndexAscTitleAsc(UUID instanceId);
    Optional<Page> findByIdAndInstanceId(UUID id, UUID instanceId);
    boolean existsByIdAndInstanceId(UUID id, UUID instanceId);

    long countByInstanceIdAndStatus(UUID instanceId, Page.PageStatus status);
}
