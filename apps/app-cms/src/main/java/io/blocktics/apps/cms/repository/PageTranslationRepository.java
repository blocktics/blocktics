package io.blocktics.apps.cms.repository;

import io.blocktics.apps.cms.domain.PageTranslation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PageTranslationRepository extends JpaRepository<PageTranslation, UUID> {
    Optional<PageTranslation> findByPageIdAndLocaleIgnoreCase(UUID pageId, String locale);
    List<PageTranslation> findByPageIdOrderByLocaleAsc(UUID pageId);
    List<PageTranslation> findByPageIdIn(Collection<UUID> pageIds);
    void deleteByPageIdAndLocaleIgnoreCase(UUID pageId, String locale);
}
