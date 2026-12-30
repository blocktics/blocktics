package io.blocktics.apps.cms.service;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import io.blocktics.apps.cms.domain.CmsTemplate;
import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.PageType;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.dto.PageLayoutDto;
import io.blocktics.apps.cms.dto.SiteTemplateSpec;
import io.blocktics.apps.cms.repository.CmsTemplateRepository;
import io.blocktics.apps.cms.repository.PageRepository;
import io.blocktics.apps.cms.repository.PageTypeRepository;
import io.blocktics.platform.api.PlatformAPI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Plantillas de sitio en JSON: páginas iniciales con su jerarquía y las columnas de su primera sección.
 */
@Service
@Transactional
public class CmsTemplateService {

    private static final Logger log = LoggerFactory.getLogger(CmsTemplateService.class);

    private final CmsTemplateRepository templateRepository;
    private final PageRepository pageRepository;
    private final PageTypeRepository pageTypeRepository;
    private final PlatformAPI platformAPI;
    private final ObjectMapper objectMapper;

    public CmsTemplateService(CmsTemplateRepository templateRepository,
                              PageRepository pageRepository,
                              PageTypeRepository pageTypeRepository,
                              PlatformAPI platformAPI) {
        this.templateRepository = templateRepository;
        this.pageRepository = pageRepository;
        this.pageTypeRepository = pageTypeRepository;
        this.platformAPI = platformAPI;
        this.objectMapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();
    }

    @Transactional(readOnly = true)
    public List<CmsTemplate> findAll() {
        return templateRepository.findByInstanceIdAndTypeOrderByNameAsc(currentInstanceId(), CmsTemplate.TemplateType.SITE);
    }

    @Transactional(readOnly = true)
    public List<CmsTemplate> findActive() {
        return templateRepository.findByInstanceIdAndTypeAndIsActiveTrueOrderByNameAsc(currentInstanceId(), CmsTemplate.TemplateType.SITE);
    }

    @Transactional(readOnly = true)
    public Optional<CmsTemplate> findById(UUID id) {
        return templateRepository.findByIdAndInstanceId(id, currentInstanceId());
    }

    public CmsTemplate create(CmsTemplate input) {
        UUID instanceId = currentInstanceId();
        String code = normalizeCode(input.getCode() != null && !input.getCode().isBlank() ? input.getCode() : input.getName());
        if (templateRepository.existsByInstanceIdAndCode(instanceId, code)) {
            throw new IllegalArgumentException("Ya existe una plantilla con el código '" + code + "' en esta instancia");
        }

        String formattedJson = validateAndFormatJson(input.getContent());

        CmsTemplate entity = new CmsTemplate();
        entity.setInstanceId(instanceId);
        entity.setName(input.getName().trim());
        entity.setCode(code);
        entity.setDescription(input.getDescription());
        entity.setContent(formattedJson);
        entity.setIsActive(input.getIsActive() != null ? input.getIsActive() : true);

        return templateRepository.save(entity);
    }

    public Optional<CmsTemplate> update(UUID id, CmsTemplate updated) {
        UUID instanceId = currentInstanceId();
        return templateRepository.findByIdAndInstanceId(id, instanceId).map(existing -> {
            existing.setName(updated.getName().trim());
            existing.setDescription(updated.getDescription());
            existing.setIsActive(updated.getIsActive() != null ? updated.getIsActive() : true);

            String newCode = normalizeCode(updated.getCode() != null && !updated.getCode().isBlank()
                ? updated.getCode() : existing.getCode());
            if (!existing.getCode().equals(newCode) && templateRepository.existsByInstanceIdAndCode(instanceId, newCode)) {
                throw new IllegalArgumentException("Ya existe una plantilla con el código '" + newCode + "'");
            }
            existing.setCode(newCode);
            existing.setContent(validateAndFormatJson(updated.getContent()));
            return templateRepository.save(existing);
        });
    }

    public boolean delete(UUID id) {
        UUID instanceId = currentInstanceId();
        return templateRepository.findByIdAndInstanceId(id, instanceId).map(t -> {
            templateRepository.delete(t);
            return true;
        }).orElse(false);
    }

    public String validateAndFormatJson(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            throw new IllegalArgumentException("El contenido JSON de la plantilla es obligatorio");
        }
        SiteTemplateSpec spec;
        try {
            spec = objectMapper.readValue(rawJson, SiteTemplateSpec.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("JSON inválido para la plantilla de sitio: " + e.getMessage());
        }
        if (spec.getPublicPages().isEmpty() && spec.getPrivatePages().isEmpty()) {
            throw new IllegalArgumentException("Una plantilla de sitio debe definir al menos una página en publicPages o privatePages");
        }
        return objectMapper.writeValueAsString(spec);
    }

    /**
     * Materializa una Plantilla de Sitio JSON sobre un sitio recién creado:
     * crea automáticamente sus páginas públicas y privadas respetando su jerarquía y sus columnas.
     *
     * @return número total de páginas creadas
     */
    public int applySiteTemplate(Site site, UUID siteTemplateId) {
        if (site == null || siteTemplateId == null) return 0;

        UUID instanceId = currentInstanceId();
        CmsTemplate siteTemplate = templateRepository.findByIdAndInstanceId(siteTemplateId, instanceId)
            .filter(t -> t.getType() == CmsTemplate.TemplateType.SITE)
            .orElseThrow(() -> new IllegalArgumentException("Plantilla de sitio no encontrada en la instancia actual"));

        SiteTemplateSpec spec;
        try {
            spec = objectMapper.readValue(siteTemplate.getContent(), SiteTemplateSpec.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("No se pudo leer el JSON de la plantilla de sitio: " + e.getMessage());
        }

        UUID authorId = platformAPI.currentUser().id();
        UUID defaultPageTypeId = pageTypeRepository.findAvailableForInstance(instanceId).stream()
            .findFirst()
            .map(PageType::getId)
            .orElse(null);

        int created = 0;
        created += createPagesRecursive(spec.getPublicPages(), true, null, site, instanceId, authorId, defaultPageTypeId);
        created += createPagesRecursive(spec.getPrivatePages(), false, null, site, instanceId, authorId, defaultPageTypeId);

        log.info("Plantilla de sitio '{}' aplicada a '{}': {} páginas creadas",
            siteTemplate.getCode(), site.getCode(), created);
        return created;
    }

    private int createPagesRecursive(List<SiteTemplateSpec.PageNode> nodes,
                                     boolean isPublic,
                                     Page parent,
                                     Site site,
                                     UUID instanceId,
                                     UUID authorId,
                                     UUID defaultPageTypeId) {
        if (nodes == null || nodes.isEmpty()) return 0;
        int count = 0;
        for (int i = 0; i < nodes.size(); i++) {
            SiteTemplateSpec.PageNode node = nodes.get(i);
            if (node.getTitle() == null || node.getTitle().isBlank()) continue;

            Page page = new Page();
            page.setInstanceId(instanceId);
            page.setSiteId(site.getId());
            page.setAuthorId(authorId);
            page.setPageTypeId(defaultPageTypeId);
            page.setParentPage(parent);
            page.setTitle(node.getTitle().trim());
            page.setSlug(normalizeCode(node.getSlug() != null && !node.getSlug().isBlank() ? node.getSlug() : node.getTitle()));
            page.setDescription(node.getDescription());
            page.setIsPublic(isPublic);
            page.setOrderIndex(i);

            boolean published = !Boolean.FALSE.equals(node.getPublished());
            page.setIsPublished(published);
            page.setStatus(published ? Page.PageStatus.PUBLISHED : Page.PageStatus.DRAFT);
            if (published) {
                page.setPublishedAt(LocalDateTime.now());
            }

            page.setLayoutData(initialLayout(node));

            Page saved = pageRepository.save(page);
            count++;

            if (node.getChildren() != null && !node.getChildren().isEmpty()) {
                count += createPagesRecursive(node.getChildren(), isPublic, saved, site, instanceId, authorId, defaultPageTypeId);
            }
        }
        return count;
    }

    /** Una sección vacía con las columnas del nodo, lista para llenar en el editor. */
    private String initialLayout(SiteTemplateSpec.PageNode node) {
        PageLayoutDto.LayoutSectionDto section = new PageLayoutDto.LayoutSectionDto();
        section.setId("sec-1");
        section.setName("Sección principal");
        section.setColumns(node.getColumns());
        section.setContentWidth(node.getContentWidth());
        section.ensureSlots();
        PageLayoutDto layout = new PageLayoutDto();
        layout.setTemplate("sections-v2");
        layout.setZones(null);
        layout.setSections(List.of(section));
        return objectMapper.writeValueAsString(layout);
    }

    /**
     * Crea las 3 plantillas de sitio base de forma idempotente para la instancia actual.
     *
     * @return cantidad de plantillas nuevas creadas
     */
    public int seedDefaultTemplates() {
        UUID instanceId = currentInstanceId();
        int created = 0;

        created += saveIfMissing(instanceId, "corporate-portal", "Portal Corporativo",
            "Sitio institucional con Inicio, Nosotros (+ Equipo), Servicios, Contacto e Intranet privada.",
            """
            {
              "locale": "es",
              "publicPages": [
                { "title": "Inicio", "slug": "inicio", "columns": "100", "contentWidth": "wide", "published": true },
                {
                  "title": "Nosotros",
                  "slug": "nosotros",
                  "columns": "67-33",
                  "published": true,
                  "children": [
                    { "title": "Equipo", "slug": "equipo", "columns": "50-50", "published": true }
                  ]
                },
                { "title": "Servicios", "slug": "servicios", "columns": "50-50", "published": true },
                { "title": "Contacto", "slug": "contacto", "columns": "67-33", "published": true }
              ],
              "privatePages": [
                { "title": "Intranet", "slug": "intranet", "columns": "75-25", "contentWidth": "full", "published": true }
              ]
            }
            """);

        created += saveIfMissing(instanceId, "intranet-team", "Intranet de Equipo",
            "Espacio privado con Dashboard, Documentación (+ Guías) y Directorio.",
            """
            {
              "locale": "es",
              "publicPages": [
                { "title": "Portada", "slug": "inicio", "columns": "100", "contentWidth": "wide", "published": true }
              ],
              "privatePages": [
                { "title": "Dashboard", "slug": "dashboard", "columns": "75-25", "contentWidth": "full", "published": true },
                {
                  "title": "Documentación",
                  "slug": "documentacion",
                  "columns": "67-33",
                  "published": true,
                  "children": [
                    { "title": "Guías", "slug": "guias", "columns": "67-33", "published": true }
                  ]
                },
                { "title": "Directorio", "slug": "directorio", "columns": "50-50", "published": true }
              ]
            }
            """);

        created += saveIfMissing(instanceId, "landing-minimal", "Landing Minimalista",
            "Sitio de una sola página pública lista para diseñar.",
            """
            {
              "locale": "es",
              "publicPages": [
                { "title": "Inicio", "slug": "inicio", "columns": "100", "contentWidth": "wide", "published": true }
              ],
              "privatePages": []
            }
            """);

        return created;
    }

    private int saveIfMissing(UUID instanceId,
                              String code,
                              String name,
                              String description,
                              String rawJson) {
        if (templateRepository.existsByInstanceIdAndCode(instanceId, code)) {
            return 0;
        }
        CmsTemplate t = new CmsTemplate();
        t.setInstanceId(instanceId);
        t.setCode(code);
        t.setName(name);
        t.setDescription(description);
        t.setContent(validateAndFormatJson(rawJson));
        t.setIsActive(true);
        templateRepository.save(t);
        return 1;
    }

    public PageLayoutDto parsePageLayout(String rawJson) {
        try {
            return objectMapper.readValue(rawJson, PageLayoutDto.class);
        } catch (Exception e) {
            return new PageLayoutDto();
        }
    }

    public SiteTemplateSpec parseSiteSpec(String rawJson) {
        try {
            return objectMapper.readValue(rawJson, SiteTemplateSpec.class);
        } catch (Exception e) {
            return new SiteTemplateSpec();
        }
    }

    /** JSON con el formato actual; si no se puede leer, el original para que se pueda corregir. */
    public String normalizeJson(String rawJson) {
        try {
            return validateAndFormatJson(rawJson);
        } catch (IllegalArgumentException e) {
            return rawJson;
        }
    }

    public String defaultJsonSkeleton() {
        return """
            {
              "locale": "es",
              "publicPages": [
                { "title": "Inicio", "slug": "inicio", "columns": "100", "contentWidth": "wide", "published": true }
              ],
              "privatePages": [
                { "title": "Panel Privado", "slug": "panel", "columns": "75-25", "contentWidth": "full", "published": true }
              ]
            }""";
    }

    private UUID currentInstanceId() {
        return platformAPI.currentTenant().instanceId();
    }

    private String normalizeCode(String raw) {
        if (raw == null || raw.isBlank()) return "plantilla";
        String normalized = Normalizer.normalize(raw.trim().toLowerCase(), Normalizer.Form.NFD)
            .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("(^-|-$)", "");
        return normalized.isBlank() ? "plantilla" : normalized;
    }
}
