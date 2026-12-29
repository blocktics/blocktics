package io.blocktics.apps.cms.repository;

import io.blocktics.apps.cms.domain.Site;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface SiteRepository extends JpaRepository<Site, UUID> {

    List<Site> findByInstanceId(UUID instanceId);
    Optional<Site> findByIdAndInstanceId(UUID id, UUID instanceId);
    boolean existsByIdAndInstanceId(UUID id, UUID instanceId);
    List<Site> findByOrganizationId(UUID organizationId);
    List<Site> findByOrganizationIdAndStatus(UUID organizationId, Site.SiteStatus status);
    Optional<Site> findByOrganizationIdAndCode(UUID organizationId, String code);
    boolean existsByOrganizationIdAndCode(UUID organizationId, String code);
    Optional<Site> findByDomain(String domain);
    List<Site> findByCodeAndStatus(String code, Site.SiteStatus status);

    long countByInstanceIdAndStatus(UUID instanceId, Site.SiteStatus status);
}
