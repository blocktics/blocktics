package io.blocktics.apps.cms.repository;

import io.blocktics.apps.cms.domain.CmsNavigationMenu;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CmsNavigationMenuRepository extends JpaRepository<CmsNavigationMenu, UUID> {

    List<CmsNavigationMenu> findByInstanceIdOrderByNameAsc(UUID instanceId);

    Optional<CmsNavigationMenu> findByIdAndInstanceId(UUID id, UUID instanceId);

    boolean existsByInstanceIdAndCode(UUID instanceId, String code);

    @Query("""
        SELECT m FROM CmsNavigationMenu m
        WHERE m.instanceId = :instanceId
          AND m.code = :code
          AND m.isActive = true
          AND (m.siteId = :siteId OR m.siteId IS NULL)
        ORDER BY CASE WHEN m.siteId = :siteId THEN 0 ELSE 1 END
        """)
    List<CmsNavigationMenu> findActiveByCodeForSite(@Param("instanceId") UUID instanceId,
                                                    @Param("siteId") UUID siteId,
                                                    @Param("code") String code);
}
