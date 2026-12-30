package io.blocktics.apps.cms.repository;

import io.blocktics.apps.cms.domain.CmsTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CmsTemplateRepository extends JpaRepository<CmsTemplate, UUID> {

    List<CmsTemplate> findByInstanceIdAndTypeOrderByNameAsc(UUID instanceId, CmsTemplate.TemplateType type);

    List<CmsTemplate> findByInstanceIdAndTypeAndIsActiveTrueOrderByNameAsc(UUID instanceId, CmsTemplate.TemplateType type);

    Optional<CmsTemplate> findByIdAndInstanceId(UUID id, UUID instanceId);

    boolean existsByInstanceIdAndCode(UUID instanceId, String code);
}
