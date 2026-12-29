package io.blocktics.apps.cms.service;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.dto.PageDto;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.platform.api.MicroAppPageScaffolderAPI;
import io.blocktics.platform.api.ObjectDataAPI;
import io.blocktics.platform.api.PlatformAPI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Genera de forma idempotente una página CMS lista para usar como interfaz de Micro-Aplicación
 * con el widget {@code object-list} enlazado a los flujos {@code CREATE} y {@code UPDATE} (ADR-0055).
 */
@Service
@Transactional
public class CmsMicroAppPageScaffolder implements MicroAppPageScaffolderAPI {

    private static final Logger log = LoggerFactory.getLogger(CmsMicroAppPageScaffolder.class);

    private final PageService pageService;
    private final SiteRepository siteRepository;
    private final PlatformAPI platformAPI;
    private final ObjectMapper objectMapper;

    public CmsMicroAppPageScaffolder(PageService pageService,
                                     SiteRepository siteRepository,
                                     PlatformAPI platformAPI,
                                     ObjectMapper objectMapper) {
        this.pageService = pageService;
        this.siteRepository = siteRepository;
        this.platformAPI = platformAPI;
        this.objectMapper = objectMapper;
    }

    @Override
    public Optional<PageScaffoldResult> scaffoldPageForObject(ObjectDataAPI.ObjectSummary object,
                                                              UUID siteId,
                                                              String createWorkflowSlug,
                                                              String manageWorkflowSlug) {
        if (object == null || object.code() == null || object.code().isBlank()) {
            return Optional.empty();
        }
        UUID instanceId = platformAPI.currentTenant().instanceId();
        Optional<Site> siteOpt = resolveSite(instanceId, siteId);
        if (siteOpt.isEmpty()) {
            return Optional.empty();
        }
        Site site = siteOpt.get();
        String code = object.code().trim().toLowerCase(Locale.ROOT);
        String pageSlug = "app-" + code;
        String publicPath = "/public/" + site.getCode() + "/" + pageSlug;

        Optional<PageDto> existing = pageService.findBySlug(site.getId(), pageSlug);
        if (existing.isPresent()) {
            return Optional.of(new PageScaffoldResult(existing.get().getId(), pageSlug, publicPath, false));
        }

        PageDto dto = new PageDto();
        dto.setSiteId(site.getId());
        dto.setTitle(object.pluralName() != null && !object.pluralName().isBlank() ? object.pluralName() : object.name());
        dto.setSlug(pageSlug);
        dto.setDescription("Micro-Aplicación generada automáticamente para gestionar " + object.pluralName() + ".");
        dto.setStatus(Page.PageStatus.PUBLISHED);
        dto.setLayoutData(buildMicroAppLayoutJson(object, createWorkflowSlug, manageWorkflowSlug));

        PageDto created = pageService.create(dto);
        log.info("Micro-App CMS page created: site={}, slug={}, id={}", site.getCode(), pageSlug, created.getId());
        return Optional.of(new PageScaffoldResult(created.getId(), pageSlug, publicPath, true));
    }

    private Optional<Site> resolveSite(UUID instanceId, UUID preferredSiteId) {
        if (preferredSiteId != null) {
            Optional<Site> byId = siteRepository.findByIdAndInstanceId(preferredSiteId, instanceId);
            if (byId.isPresent()) return byId;
        }
        return siteRepository.findByInstanceId(instanceId).stream().findFirst();
    }

    private String buildMicroAppLayoutJson(ObjectDataAPI.ObjectSummary object,
                                           String createWorkflowSlug,
                                           String manageWorkflowSlug) {
        Map<String, Object> widgetConfig = new LinkedHashMap<>();
        widgetConfig.put("objectCode", object.code());
        widgetConfig.put("title", object.pluralName() != null && !object.pluralName().isBlank() ? object.pluralName() : object.name());
        widgetConfig.put("subtitle", "Consulta, registra y gestiona " + object.pluralName().toLowerCase(Locale.ROOT) + " en tiempo real.");
        widgetConfig.put("layout", "table");
        widgetConfig.put("limit", 25);
        widgetConfig.put("allowSearch", true);
        widgetConfig.put("createWorkflowSlug", createWorkflowSlug != null ? createWorkflowSlug : "");
        widgetConfig.put("createButtonLabel", "+ Nuevo " + object.name());
        widgetConfig.put("rowActionWorkflowSlug", manageWorkflowSlug != null ? manageWorkflowSlug : "");
        widgetConfig.put("rowActionLabel", "Gestionar");

        Map<String, Object> widgetItem = new LinkedHashMap<>();
        widgetItem.put("type", "widget");
        widgetItem.put("widgetCode", "object-list");
        widgetItem.put("config", widgetConfig);

        Map<String, Object> zones = new LinkedHashMap<>();
        zones.put("hero", List.of());
        zones.put("main", List.of(widgetItem));
        zones.put("sidebar", List.of());
        zones.put("footer", List.of());

        Map<String, Object> layout = new LinkedHashMap<>();
        layout.put("template", "standard");
        layout.put("zones", zones);

        try {
            return objectMapper.writeValueAsString(layout);
        } catch (Exception e) {
            return "{\"template\":\"standard\",\"zones\":{\"hero\":[],\"main\":[],\"sidebar\":[],\"footer\":[]}}";
        }
    }
}
