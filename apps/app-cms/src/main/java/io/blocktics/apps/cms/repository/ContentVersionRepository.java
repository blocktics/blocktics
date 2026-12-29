package io.blocktics.apps.cms.repository;

import io.blocktics.apps.cms.domain.ContentVersion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ContentVersionRepository extends JpaRepository<ContentVersion, UUID> {

    List<ContentVersion> findByContentIdOrderByVersionNumberDesc(UUID contentId);

    @Query("SELECT MAX(cv.versionNumber) FROM ContentVersion cv WHERE cv.content.id = :contentId")
    Optional<Integer> findMaxVersionNumberByContentId(@Param("contentId") UUID contentId);

    Optional<ContentVersion> findByContentIdAndVersionNumber(UUID contentId, Integer versionNumber);

    long countByContentId(UUID contentId);
}
