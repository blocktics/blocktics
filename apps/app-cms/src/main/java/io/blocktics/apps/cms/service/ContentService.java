package io.blocktics.apps.cms.service;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.cms.domain.Content;
import io.blocktics.apps.cms.domain.ContentStructure;
import io.blocktics.apps.cms.domain.ContentTemplate;
import io.blocktics.apps.cms.domain.ContentVersion;
import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.VisibilityWindow;
import io.blocktics.apps.cms.dto.ContentDto;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.repository.ContentStructureRepository;
import io.blocktics.apps.cms.repository.ContentTemplateRepository;
import io.blocktics.apps.cms.repository.ContentVersionRepository;
import io.blocktics.apps.cms.repository.PageRepository;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.platform.api.PlatformAPI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional
public class ContentService {

    private static final Logger log = LoggerFactory.getLogger(ContentService.class);

    private final ContentRepository contentRepository;
    private final ContentVersionRepository contentVersionRepository;
    private final PageRepository pageRepository;
    private final SiteRepository siteRepository;
    private final PlatformAPI platformAPI;
    private final ContentStructureRepository structureRepository;
    private final ContentTemplateRepository templateRepository;
    private final ContentStructureService structureService;
    private final ContentRenderService renderService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ContentService(ContentRepository contentRepository,
                          ContentVersionRepository contentVersionRepository,
                          PageRepository pageRepository,
                          SiteRepository siteRepository,
                          PlatformAPI platformAPI) {
        this(contentRepository, contentVersionRepository, pageRepository, siteRepository, platformAPI,
             null, null, null, null);
    }

    @Autowired
    public ContentService(ContentRepository contentRepository,
                          ContentVersionRepository contentVersionRepository,
                          PageRepository pageRepository,
                          SiteRepository siteRepository,
                          PlatformAPI platformAPI,
                          ContentStructureRepository structureRepository,
                          ContentTemplateRepository templateRepository,
                          ContentStructureService structureService,
                          ContentRenderService renderService) {
        this.contentRepository = contentRepository;
        this.contentVersionRepository = contentVersionRepository;
        this.pageRepository = pageRepository;
        this.siteRepository = siteRepository;
        this.platformAPI = platformAPI;
        this.structureRepository = structureRepository;
        this.templateRepository = templateRepository;
        this.structureService = structureService;
        this.renderService = renderService;
    }

    @Transactional(readOnly = true)
    public List<ContentDto> findAll() {
        return findByInstance(currentInstanceId());
    }

    @Transactional(readOnly = true)
    public List<ContentDto> findBySite(UUID siteId) {
        if (siteId == null) return List.of();
        UUID instanceId = currentInstanceId();
        return contentRepository.findBySiteIdAndInstanceIdAndArchivedFalseOrderByCreatedAtDesc(siteId, instanceId)
            .stream().map(ContentDto::from).toList();
    }

    @Transactional(readOnly = true)
    public List<ContentDto> findGlobal() {
        return contentRepository.findByInstanceIdAndSiteIdIsNullAndArchivedFalseOrderByCreatedAtDesc(currentInstanceId())
            .stream().map(ContentDto::from).toList();
    }

    @Transactional(readOnly = true)
    public List<ContentDto> findBySiteIncludingGlobal(UUID siteId) {
        if (siteId == null) return findGlobal();
        return contentRepository.findForSiteIncludingGlobal(siteId, currentInstanceId())
            .stream().map(ContentDto::from).toList();
    }

    @Transactional(readOnly = true)
    public List<ContentDto> findByInstance(UUID instanceId) {
        return contentRepository.findByInstanceIdAndArchivedFalseOrderByCreatedAtDesc(requireCurrentInstance(instanceId))
            .stream().map(ContentDto::from).toList();
    }

    @Transactional(readOnly = true)
    public Optional<ContentDto> findById(UUID id) {
        return contentRepository.findByIdAndInstanceId(id, currentInstanceId()).map(ContentDto::from);
    }

    @Transactional(readOnly = true)
    public List<ContentDto> findByPage(UUID pageId) {
        return contentRepository.findByPageIdAndInstanceIdOrderByOrderIndexAsc(pageId, currentInstanceId())
            .stream().map(ContentDto::from).toList();
    }

    public ContentDto create(ContentDto dto) {
        UUID authorId = null;
        try {
            authorId = platformAPI.currentUser().id();
        } catch (Exception ignored) {
            authorId = dto.getAuthorId();
        }
        if (authorId == null) {
            throw new IllegalArgumentException("authorId es requerido — usar PlatformAPI.currentUser()");
        }
        if (dto.getTitle() == null || dto.getTitle().isBlank()) {
            throw new IllegalArgumentException("El título es requerido");
        }
        if (dto.getStructureId() == null && (dto.getBody() == null || dto.getBody().isBlank())) {
            throw new IllegalArgumentException("Debes seleccionar una estructura y una plantilla para crear el contenido");
        }

        Content content = new Content();
        content.setTitle(dto.getTitle());
        content.setBody(dto.getBody() != null ? dto.getBody() : "");
        content.setExcerpt(dto.getExcerpt());
        UUID instanceId = currentInstanceId();
        content.setInstanceId(instanceId);
        content.setAuthorId(authorId);
        content.setStatus(dto.getStatus() != null ? dto.getStatus() : Content.ContentStatus.DRAFT);
        content.setCategory(dto.getCategory());
        content.setTags(dto.getTags());
        content.setFeaturedImageUrl(dto.getFeaturedImageUrl());
        content.setSeoTitle(dto.getSeoTitle());
        content.setSeoDescription(dto.getSeoDescription());
        content.setSeoKeywords(dto.getSeoKeywords());
        content.applyVisibility(validWindow(dto));
        content.setArchived(false);
        content.setContentVersion(1);

        if (dto.getSlug() != null && !dto.getSlug().isBlank()) {
            content.setSlug(dto.getSlug());
        }

        if (dto.getSiteId() != null) {
            if (!siteRepository.findByIdAndInstanceId(dto.getSiteId(), instanceId).isPresent()) {
                throw new IllegalArgumentException("El sitio no pertenece al tenant actual");
            }
            content.setSiteId(dto.getSiteId());
        }

        if (dto.getPageId() != null) {
            Page page = pageRepository.findByIdAndInstanceId(dto.getPageId(), instanceId)
                .orElseThrow(() -> new IllegalArgumentException("Página no encontrada: " + dto.getPageId()));
            if (content.getSiteId() != null && !content.getSiteId().equals(page.getSiteId())) {
                throw new IllegalArgumentException("La página no pertenece al sitio especificado");
            }
            content.setPage(page);
            if (content.getSiteId() == null) {
                content.setSiteId(page.getSiteId());
            }
        }

        applyStructureAndTemplate(content, dto, instanceId);

        Content saved = contentRepository.save(content);
        log.info("Contenido creado: {} ({})", saved.getTitle(), saved.getId());
        return ContentDto.from(saved);
    }

    public Optional<ContentDto> update(UUID id, ContentDto dto) {
        UUID instanceId = currentInstanceId();
        VisibilityWindow window = validWindow(dto);
        return contentRepository.findByIdAndInstanceId(id, instanceId).map(content -> {
            UUID authorId = null;
            try {
                authorId = platformAPI.currentUser().id();
            } catch (Exception ignored) {
                authorId = dto.getAuthorId();
            }
            if (authorId == null) {
                authorId = content.getAuthorId();
            }
            // Guardar versión antes de actualizar
            ContentVersion version = ContentVersion.snapshot(content, authorId, "Actualización");
            contentVersionRepository.save(version);

            content.setTitle(dto.getTitle());
            if (dto.getBody() != null) {
                content.setBody(dto.getBody());
            }
            content.setExcerpt(dto.getExcerpt());
            content.setCategory(dto.getCategory());
            content.setTags(dto.getTags());
            content.setFeaturedImageUrl(dto.getFeaturedImageUrl());
            content.setSeoTitle(dto.getSeoTitle());
            content.setSeoDescription(dto.getSeoDescription());
            content.setSeoKeywords(dto.getSeoKeywords());
            content.applyVisibility(window);
            content.setContentVersion(content.getContentVersion() + 1);

            if (dto.getStatus() != null) {
                content.setStatus(dto.getStatus());
            }
            if (dto.getSiteId() != null) {
                if (!siteRepository.findByIdAndInstanceId(dto.getSiteId(), instanceId).isPresent()) {
                    throw new IllegalArgumentException("El sitio no pertenece al tenant actual");
                }
                content.setSiteId(dto.getSiteId());
            } else {
                content.setSiteId(null);
            }
            if (dto.getPageId() != null) {
                Page page = pageRepository.findByIdAndInstanceId(dto.getPageId(), instanceId)
                    .orElseThrow(() -> new IllegalArgumentException("Página no encontrada: " + dto.getPageId()));
                if (content.getSiteId() != null && !content.getSiteId().equals(page.getSiteId())) {
                    throw new IllegalArgumentException("La página no pertenece al sitio especificado");
                }
                content.setPage(page);
                if (content.getSiteId() == null && page != null) {
                    content.setSiteId(page.getSiteId());
                }
            } else {
                content.setPage(null);
            }

            if (dto.getSlug() != null && !dto.getSlug().isBlank()) {
                content.setSlug(dto.getSlug());
            }

            if (dto.getStructureId() == null && content.getStructureId() != null) {
                dto.setStructureId(content.getStructureId());
            }
            if (dto.getTemplateId() == null && content.getTemplateId() != null) {
                dto.setTemplateId(content.getTemplateId());
            }
            applyStructureAndTemplate(content, dto, instanceId);

            return ContentDto.from(contentRepository.save(content));
        });
    }

    public Optional<ContentDto> publish(UUID id) {
        return contentRepository.findByIdAndInstanceId(id, currentInstanceId()).map(content -> {
            content.publish();
            return ContentDto.from(contentRepository.save(content));
        });
    }

    public Optional<ContentDto> archive(UUID id) {
        return contentRepository.findByIdAndInstanceId(id, currentInstanceId()).map(content -> {
            content.archive();
            return ContentDto.from(contentRepository.save(content));
        });
    }

    public boolean delete(UUID id) {
        UUID instanceId = currentInstanceId();
        if (!contentRepository.existsByIdAndInstanceId(id, instanceId)) return false;
        contentRepository.deleteById(id);
        log.info("Contenido eliminado: {}", id);
        return true;
    }

    private static VisibilityWindow validWindow(ContentDto dto) {
        return VisibilityWindow.validated(dto.getVisibleFrom(), dto.getVisibleUntil(), Boolean.TRUE.equals(dto.getVisibleYearly()));
    }

    private void applyStructureAndTemplate(Content content, ContentDto dto, UUID instanceId) {
        if (structureRepository == null || templateRepository == null || structureService == null) {
            if (dto.getStructureId() != null) {
                content.setStructureId(dto.getStructureId());
                content.setTemplateId(dto.getTemplateId());
                content.setData(parseDataMap(dto));
            }
            return;
        }

        UUID targetStructureId = dto.getStructureId();
        UUID targetTemplateId = dto.getTemplateId();
        Map<String, Object> rawData = parseDataMap(dto);

        // Garantizar que todo contenido tenga estructura y plantilla (usa Contenido Básico por defecto si no se indicó)
        if (targetStructureId == null) {
            ContentStructureService.DefaultStructurePair def = structureService.ensureDefaultStructureAndTemplate(instanceId);
            targetStructureId = def.structure().getId();
            targetTemplateId = def.template().getId();
            if (rawData.isEmpty()) {
                java.util.Map<String, Object> fallbackData = new java.util.LinkedHashMap<>();
                fallbackData.put("titulo", content.getTitle() != null ? content.getTitle() : "");
                fallbackData.put("descripcion", content.getExcerpt() != null ? content.getExcerpt() : "");
                fallbackData.put("contenido_html", content.getBody() != null ? content.getBody() : "");
                rawData = fallbackData;
            }
        }

        UUID resolvedStructureId = targetStructureId;
        ContentStructure structure = structureRepository.findByIdAndInstanceId(resolvedStructureId, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("La estructura seleccionada no existe o no pertenece al tenant actual."));

        if (targetTemplateId == null) {
            throw new IllegalArgumentException("Debes seleccionar una plantilla de visualización asociada a la estructura.");
        }
        ContentTemplate template = templateRepository.findByIdAndInstanceId(targetTemplateId, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("La plantilla seleccionada no existe o no pertenece al tenant actual."));

        if (!structure.getId().equals(template.getStructureId())) {
            throw new IllegalArgumentException("La plantilla seleccionada no pertenece a la estructura '" + structure.getName() + "'.");
        }

        Map<String, Object> normalizedData = structureService.validateAndNormalizeData(structure, rawData);

        content.setStructureId(structure.getId());
        content.setTemplateId(template.getId());
        content.setData(normalizedData);

        if (renderService != null) {
            String rendered = renderService.renderContent(content);
            content.setBody(rendered != null ? rendered : "");
        } else if (content.getBody() == null) {
            content.setBody("");
        }
    }

    private Map<String, Object> parseDataMap(ContentDto dto) {
        if (dto.getData() != null && !dto.getData().isEmpty()) {
            return dto.getData();
        }
        if (dto.getDataJson() != null && !dto.getDataJson().isBlank()) {
            try {
                return objectMapper.readValue(dto.getDataJson(), new TypeReference<Map<String, Object>>() {});
            } catch (Exception e) {
                throw new IllegalArgumentException("Los datos estructurados del contenido no tienen un formato JSON válido: " + e.getMessage());
            }
        }
        return Map.of();
    }

    private UUID currentInstanceId() {
        return platformAPI.currentTenant().instanceId();
    }

    private UUID requireCurrentInstance(UUID requestedInstanceId) {
        UUID current = currentInstanceId();
        if (!current.equals(requestedInstanceId)) {
            throw new IllegalArgumentException("El tenant solicitado no coincide con el tenant autenticado");
        }
        return current;
    }
}
