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
 * Servicio de Plantillas JSON (Plantillas de Página y Plantillas de Sitio).
 * Mantiene el formato lo más simple posible: JSON puro validado con Jackson.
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
    public List<CmsTemplate> findAllByType(CmsTemplate.TemplateType type) {
        return templateRepository.findByInstanceIdAndTypeOrderByNameAsc(currentInstanceId(), type);
    }

    @Transactional(readOnly = true)
    public List<CmsTemplate> findGlobalByType(CmsTemplate.TemplateType type) {
        return templateRepository.findByInstanceIdAndSiteIdIsNullAndTypeOrderByNameAsc(currentInstanceId(), type);
    }

    @Transactional(readOnly = true)
    public List<CmsTemplate> findForSiteIncludingGlobal(UUID siteId, CmsTemplate.TemplateType type) {
        if (siteId == null) {
            return findGlobalByType(type);
        }
        return templateRepository.findForSiteIncludingGlobal(currentInstanceId(), siteId, type);
    }

    @Transactional(readOnly = true)
    public List<CmsTemplate> findActiveByType(CmsTemplate.TemplateType type) {
        return templateRepository.findByInstanceIdAndTypeAndIsActiveTrueOrderByNameAsc(currentInstanceId(), type);
    }

    @Transactional(readOnly = true)
    public List<CmsTemplate> findActiveForSiteIncludingGlobal(UUID siteId, CmsTemplate.TemplateType type) {
        if (siteId == null) {
            return findActiveByType(type);
        }
        return templateRepository.findActiveForSiteIncludingGlobal(currentInstanceId(), siteId, type);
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

        CmsTemplate.TemplateType type = input.getType() != null ? input.getType() : CmsTemplate.TemplateType.PAGE;
        String formattedJson = validateAndFormatJson(type, input.getContent());

        CmsTemplate entity = new CmsTemplate();
        entity.setInstanceId(instanceId);
        // Plantillas de Sitio siempre son Globales (siteId = null); Plantillas de Página pueden ser Globales o de un Sitio
        entity.setSiteId(type == CmsTemplate.TemplateType.SITE ? null : input.getSiteId());
        entity.setName(input.getName().trim());
        entity.setCode(code);
        entity.setDescription(input.getDescription());
        entity.setType(type);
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
            existing.setContent(validateAndFormatJson(existing.getType(), updated.getContent()));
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

    /**
     * Valida y formatea el JSON según el tipo de plantilla (PAGE o SITE).
     */
    public String validateAndFormatJson(CmsTemplate.TemplateType type, String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            throw new IllegalArgumentException("El contenido JSON de la plantilla es obligatorio");
        }
        try {
            if (type == CmsTemplate.TemplateType.SITE) {
                SiteTemplateSpec spec = objectMapper.readValue(rawJson, SiteTemplateSpec.class);
                if (spec.getPublicPages().isEmpty() && spec.getPrivatePages().isEmpty()) {
                    throw new IllegalArgumentException("Una plantilla de sitio debe definir al menos una página en publicPages o privatePages");
                }
                return objectMapper.writeValueAsString(spec);
            } else {
                PageLayoutDto layout = objectMapper.readValue(rawJson, PageLayoutDto.class);
                return objectMapper.writeValueAsString(layout);
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("JSON inválido para plantilla " + type + ": " + e.getMessage());
        }
    }

    /**
     * Resuelve el JSON de distribución de una Plantilla de Página para aplicarlo a una página nueva.
     */
    @Transactional(readOnly = true)
    public Optional<String> resolvePageTemplateLayout(UUID pageTemplateId) {
        if (pageTemplateId == null) return Optional.empty();
        return templateRepository.findByIdAndInstanceId(pageTemplateId, currentInstanceId())
            .filter(t -> t.getType() == CmsTemplate.TemplateType.PAGE)
            .map(CmsTemplate::getContent);
    }

    /**
     * Materializa una Plantilla de Sitio JSON sobre un sitio recién creado:
     * crea automáticamente sus páginas públicas y privadas respetando jerarquía y plantillas de página.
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

            if (node.getPageTemplate() != null && !node.getPageTemplate().isBlank()) {
                templateRepository.findByInstanceIdAndTypeAndCode(
                    instanceId, CmsTemplate.TemplateType.PAGE, node.getPageTemplate().trim()
                ).ifPresent(pt -> {
                    page.setTemplateId(pt.getId());
                    page.setLayoutData(pt.getContent());
                });
            }

            Page saved = pageRepository.save(page);
            count++;

            if (node.getChildren() != null && !node.getChildren().isEmpty()) {
                count += createPagesRecursive(node.getChildren(), isPublic, saved, site, instanceId, authorId, defaultPageTypeId);
            }
        }
        return count;
    }

    /**
     * Crea plantillas base (4 de Página + 3 de Sitio) de forma idempotente para la instancia actual.
     *
     * @return cantidad de plantillas nuevas creadas
     */
    public int seedDefaultTemplates() {
        UUID instanceId = currentInstanceId();
        int created = 0;

        // ── Plantillas de Página ─────────────────────────────────────────────
        created += saveIfMissing(instanceId, CmsTemplate.TemplateType.PAGE,
            "landing", "Landing (Ancho completo)",
            "Página limpia de una columna a ancho amplio, ideal para portadas.",
            """
            {
              "template": "landing",
              "containerWidth": "wide",
              "columnSplit": "100-0",
              "mainRatio": 100,
              "sidebarRatio": 0,
              "zones": { "hero": [], "main": [], "sidebar": [], "footer": [] }
            }
            """);

        created += saveIfMissing(instanceId, CmsTemplate.TemplateType.PAGE,
            "article-sidebar", "Artículo + Barra Lateral (67/33)",
            "Distribución clásica con contenido principal y columna lateral.",
            """
            {
              "template": "article-sidebar",
              "containerWidth": "boxed",
              "columnSplit": "67-33",
              "mainRatio": 67,
              "sidebarRatio": 33,
              "zones": { "hero": [], "main": [], "sidebar": [], "footer": [] }
            }
            """);

        created += saveIfMissing(instanceId, CmsTemplate.TemplateType.PAGE,
            "two-columns", "Dos Columnas Iguales (50/50)",
            "Dos columnas simétricas para comparativas o formularios.",
            """
            {
              "template": "two-columns",
              "containerWidth": "boxed",
              "columnSplit": "50-50",
              "mainRatio": 50,
              "sidebarRatio": 50,
              "zones": { "hero": [], "main": [], "sidebar": [], "footer": [] }
            }
            """);

        created += saveIfMissing(instanceId, CmsTemplate.TemplateType.PAGE,
            "portal-fluid", "Portal Fluido (75/25)",
            "Ancho fluido ideal para dashboards e intranets.",
            """
            {
              "template": "portal-fluid",
              "containerWidth": "fluid",
              "columnSplit": "75-25",
              "mainRatio": 75,
              "sidebarRatio": 25,
              "zones": { "hero": [], "main": [], "sidebar": [], "footer": [] }
            }
            """);

        // ── Plantillas de Sitio ──────────────────────────────────────────────
        created += saveIfMissing(instanceId, CmsTemplate.TemplateType.SITE,
            "corporate-portal", "Portal Corporativo",
            "Sitio institucional con Inicio, Nosotros (+ Equipo), Servicios, Contacto e Intranet privada.",
            """
            {
              "locale": "es",
              "publicPages": [
                { "title": "Inicio", "slug": "inicio", "pageTemplate": "landing", "published": true },
                {
                  "title": "Nosotros",
                  "slug": "nosotros",
                  "pageTemplate": "article-sidebar",
                  "published": true,
                  "children": [
                    { "title": "Equipo", "slug": "equipo", "pageTemplate": "two-columns", "published": true }
                  ]
                },
                { "title": "Servicios", "slug": "servicios", "pageTemplate": "two-columns", "published": true },
                { "title": "Contacto", "slug": "contacto", "pageTemplate": "article-sidebar", "published": true }
              ],
              "privatePages": [
                { "title": "Intranet", "slug": "intranet", "pageTemplate": "portal-fluid", "published": true }
              ]
            }
            """);

        created += saveIfMissing(instanceId, CmsTemplate.TemplateType.SITE,
            "intranet-team", "Intranet de Equipo",
            "Espacio privado con Dashboard, Documentación (+ Guías) y Directorio.",
            """
            {
              "locale": "es",
              "publicPages": [
                { "title": "Portada", "slug": "inicio", "pageTemplate": "landing", "published": true }
              ],
              "privatePages": [
                { "title": "Dashboard", "slug": "dashboard", "pageTemplate": "portal-fluid", "published": true },
                {
                  "title": "Documentación",
                  "slug": "documentacion",
                  "pageTemplate": "article-sidebar",
                  "published": true,
                  "children": [
                    { "title": "Guías", "slug": "guias", "pageTemplate": "article-sidebar", "published": true }
                  ]
                },
                { "title": "Directorio", "slug": "directorio", "pageTemplate": "two-columns", "published": true }
              ]
            }
            """);

        created += saveIfMissing(instanceId, CmsTemplate.TemplateType.SITE,
            "landing-minimal", "Landing Minimalista",
            "Sitio de una sola página pública lista para diseñar.",
            """
            {
              "locale": "es",
              "publicPages": [
                { "title": "Inicio", "slug": "inicio", "pageTemplate": "landing", "published": true }
              ],
              "privatePages": []
            }
            """);

        return created;
    }

    private int saveIfMissing(UUID instanceId,
                              CmsTemplate.TemplateType type,
                              String code,
                              String name,
                              String description,
                              String rawJson) {
        if (templateRepository.existsByInstanceIdAndCode(instanceId, code)) {
            return 0;
        }
        CmsTemplate t = new CmsTemplate();
        t.setInstanceId(instanceId);
        t.setType(type);
        t.setCode(code);
        t.setName(name);
        t.setDescription(description);
        t.setContent(validateAndFormatJson(type, rawJson));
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

    public String defaultJsonSkeleton(CmsTemplate.TemplateType type) {
        if (type == CmsTemplate.TemplateType.SITE) {
            return """
                {
                  "locale": "es",
                  "publicPages": [
                    { "title": "Inicio", "slug": "inicio", "pageTemplate": "landing", "published": true }
                  ],
                  "privatePages": [
                    { "title": "Panel Privado", "slug": "panel", "pageTemplate": "portal-fluid", "published": true }
                  ]
                }""";
        }
        return """
            {
              "template": "custom",
              "containerWidth": "boxed",
              "columnSplit": "67-33",
              "mainRatio": 67,
              "sidebarRatio": 33,
              "zones": {
                "hero": [],
                "main": [],
                "sidebar": [],
                "footer": []
              }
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
