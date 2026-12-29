package io.blocktics.apps.cms.repository;

import io.blocktics.apps.cms.domain.ContentTranslation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ContentTranslationRepository extends JpaRepository<ContentTranslation, UUID> {
    Optional<ContentTranslation> findByContentIdAndLocaleIgnoreCase(UUID contentId, String locale);
    List<ContentTranslation> findByContentIdOrderByLocaleAsc(UUID contentId);
    void deleteByContentIdAndLocaleIgnoreCase(UUID contentId, String locale);
}
