package io.blocktics.apps.cms.service;

import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.platform.api.SiteContextProvider;
import io.blocktics.platform.api.SiteSummary;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Implementación de SiteContextProvider respaldada por app-cms.
 * Permite al shell admin (blocktics-core) listar y conmutar sitios de la instancia activa.
 */
@Component
public class CmsSiteContextProvider implements SiteContextProvider {

    private final SiteRepository siteRepository;

    public CmsSiteContextProvider(SiteRepository siteRepository) {
        this.siteRepository = siteRepository;
    }

    @Override
    public List<SiteSummary> findSitesForInstance(UUID instanceId) {
        if (instanceId == null) {
            return List.of();
        }
        return siteRepository.findByInstanceId(instanceId).stream()
            .sorted(Comparator.comparing(Site::getName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
            .map(s -> new SiteSummary(
                s.getId(),
                s.getInstanceId(),
                s.getName(),
                s.getCode(),
                s.getDomain(),
                s.getStatus() == Site.SiteStatus.ACTIVE
            ))
            .toList();
    }
}
