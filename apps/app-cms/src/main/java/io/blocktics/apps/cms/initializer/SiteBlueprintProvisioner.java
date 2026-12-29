package io.blocktics.apps.cms.initializer;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.cms.domain.Content;
import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.PageType;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.dto.PageLayoutDto;
import io.blocktics.apps.cms.dto.SiteThemeConfig;
import io.blocktics.apps.cms.initializer.SiteBlueprintCatalog.BlueprintDefinition;
import io.blocktics.apps.cms.initializer.SiteBlueprintCatalog.ContentSeed;
import io.blocktics.apps.cms.initializer.SiteBlueprintCatalog.FeatureItem;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.repository.PageRepository;
import io.blocktics.apps.cms.repository.PageTypeRepository;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.apps.cms.service.BuiltInContentCatalog;
import io.blocktics.apps.cms.service.ContentStructureService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Aprovisiona un sitio completo a partir de cualquiera de los 12 blueprints del
 * {@link SiteBlueprintCatalog}, aplicando la paleta de colores ({@link SiteThemeConfig})
 * elegida por el usuario final.
 */
@Service
@Transactional
public class SiteBlueprintProvisioner {

    private final SiteBlueprintCatalog catalog;
    private final SiteRepository siteRepository;
    private final ContentRepository contentRepository;
    private final PageRepository pageRepository;
    private final PageTypeRepository pageTypeRepository;
    private final ContentStructureService structureService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public SiteBlueprintProvisioner(SiteBlueprintCatalog catalog,
                                    SiteRepository siteRepository,
                                    ContentRepository contentRepository,
                                    PageRepository pageRepository,
                                    PageTypeRepository pageTypeRepository) {
        this(catalog, siteRepository, contentRepository, pageRepository, pageTypeRepository, null);
    }

    @Autowired
    public SiteBlueprintProvisioner(SiteBlueprintCatalog catalog,
                                    SiteRepository siteRepository,
                                    ContentRepository contentRepository,
                                    PageRepository pageRepository,
                                    PageTypeRepository pageTypeRepository,
                                    ContentStructureService structureService) {
        this.catalog = catalog;
        this.siteRepository = siteRepository;
        this.contentRepository = contentRepository;
        this.pageRepository = pageRepository;
        this.pageTypeRepository = pageTypeRepository;
        this.structureService = structureService;
    }

    public Site provision(UUID instanceId,
                          UUID organizationId,
                          UUID authorId,
                          String blueprintId,
                          String siteName,
                          String siteCode,
                          String domain,
                          SiteThemeConfig theme) {
        BlueprintDefinition bp = catalog.findById(blueprintId)
                .orElseThrow(() -> new IllegalArgumentException("Blueprint desconocido: " + blueprintId));

        UUID resolvedOrgId = resolveOrganizationId(instanceId, organizationId);
        UUID resolvedAuthorId = authorId != null ? authorId : instanceId;
        String resolvedCode = normalizeCode(siteCode != null && !siteCode.isBlank() ? siteCode : bp.defaultSiteCode());
        String resolvedName = (siteName != null && !siteName.isBlank()) ? siteName.trim() : bp.name();
        SiteThemeConfig resolvedTheme = theme != null ? theme : SiteThemeConfig.presetOf(bp.defaultThemePreset());

        // 1. Crear o actualizar Site con el tema elegido
        Site site = siteRepository.findByOrganizationIdAndCode(resolvedOrgId, resolvedCode)
                .or(() -> siteRepository.findByInstanceId(instanceId).stream()
                        .filter(s -> resolvedCode.equalsIgnoreCase(s.getCode()))
                        .findFirst())
                .orElseGet(() -> {
                    Site s = new Site();
                    s.setInstanceId(instanceId);
                    s.setOrganizationId(resolvedOrgId);
                    s.setCode(resolvedCode);
                    s.setLocale("es-CO");
                    s.setStatus(Site.SiteStatus.ACTIVE);
                    return s;
                });

        site.setName(resolvedName);
        site.setDescription(bp.tagline());
        if (domain != null && !domain.isBlank()) {
            site.setDomain(domain.trim().toLowerCase());
        } else if (site.getDomain() == null) {
            site.setDomain(resolvedCode + ".local");
        }
        Map<String, Object> siteCfg = site.getConfig() != null ? new LinkedHashMap<>(site.getConfig()) : new LinkedHashMap<>();
        siteCfg.put("theme", resolvedTheme.toMap());
        siteCfg.put("blueprintId", bp.id());
        site.setConfig(siteCfg);
        site = siteRepository.save(site);

        // 2. Crear contenidos semilla (idempotente por slug, siempre con estructura y plantilla por defecto)
        Map<String, ContentStructureService.DefaultStructurePair> builtInPairs = structureService != null
                ? structureService.ensureBuiltInStructuresAndTemplates(instanceId)
                : Map.of();
        ContentStructureService.DefaultStructurePair defaultPair =
                builtInPairs.get(ContentStructureService.DEFAULT_STRUCTURE_CODE);
        List<Content> savedContents = new ArrayList<>();
        int cIdx = 1;
        for (ContentSeed seed : bp.contents()) {
            Optional<Content> existing = contentRepository.findBySiteIdAndInstanceIdAndSlugAndArchivedFalse(
                    site.getId(), instanceId, seed.slug());
            if (existing.isPresent()) {
                savedContents.add(existing.get());
                continue;
            }
            Content c = new Content();
            c.setInstanceId(instanceId);
            c.setSiteId(site.getId());
            c.setAuthorId(resolvedAuthorId);
            c.setSlug(seed.slug());
            c.setTitle(seed.title());
            c.setCategory(seed.category());
            c.setExcerpt(seed.excerpt());
            c.setBody(seed.body());
            c.setFeaturedImageUrl(seed.imageUrl());
            c.setStatus(Content.ContentStatus.PUBLISHED);
            c.setPublishedAt(LocalDateTime.now());
            c.setArchived(false);
            c.setOrderIndex(cIdx++);
            if (defaultPair != null) {
                c.setStructureId(defaultPair.structure().getId());
                c.setTemplateId(defaultPair.template().getId());
            }
            Map<String, Object> basicData = new LinkedHashMap<>();
            basicData.put("titulo", seed.title() != null ? seed.title() : "");
            basicData.put("descripcion", seed.excerpt() != null ? seed.excerpt() : "");
            basicData.put("contenido_html", seed.body() != null ? seed.body() : "");
            c.setData(basicData);
            savedContents.add(contentRepository.save(c));
        }

        // 2.5 Crear contenidos estructurados reutilizables (Hero, Bento de Beneficios, Tarjeta de Contacto)
        String baseUrl = "/public/" + site.getCode();
        Content heroContent = ensureStructuredBlockContent(
                site, instanceId, resolvedAuthorId, "bloque-hero-inicio",
                "Hero Principal — " + resolvedName, "bloques", bp.heroSubtitle(), 101,
                builtInPairs.get(BuiltInContentCatalog.CODE_HERO_BANNER),
                buildHeroData(bp, baseUrl)
        );
        Content featuresContent = ensureStructuredBlockContent(
                site, instanceId, resolvedAuthorId, "bloque-beneficios",
                "Beneficios — " + resolvedName, "bloques", bp.tagline(), 102,
                builtInPairs.get(BuiltInContentCatalog.CODE_FEATURE_GRID),
                buildFeatureGridData(bp)
        );
        Content contactContent = ensureStructuredBlockContent(
                site, instanceId, resolvedAuthorId, "bloque-contacto",
                "Contacto — " + resolvedName, "bloques", bp.contactSubtitle(), 103,
                builtInPairs.get(BuiltInContentCatalog.CODE_CONTACT_CTA),
                buildContactData(bp, baseUrl)
        );

        // 3. Crear páginas según el arquetipo del blueprint
        UUID pageTypeId = resolveDefaultPageTypeId(instanceId);
        List<String> titles = bp.pageTitles();

        createPageIfMissing(site, instanceId, resolvedAuthorId, pageTypeId, "inicio",
                titles.get(0), bp.heroSubtitle(), 1,
                buildHomeLayout(bp, baseUrl, savedContents, heroContent, featuresContent, contactContent));

        String secondSlug = normalizeCode(titles.get(1));
        createPageIfMissing(site, instanceId, resolvedAuthorId, pageTypeId, secondSlug,
                titles.get(1), bp.tagline(), 2,
                buildCatalogPageLayout(bp, baseUrl, savedContents, contactContent));

        String thirdSlug = normalizeCode(titles.get(2));
        createPageIfMissing(site, instanceId, resolvedAuthorId, pageTypeId, thirdSlug,
                titles.get(2), bp.tagline(), 3,
                buildSecondaryPageLayout(bp, baseUrl, featuresContent));

        String fourthSlug = normalizeCode(titles.get(3));
        createPageIfMissing(site, instanceId, resolvedAuthorId, pageTypeId, fourthSlug,
                titles.get(3), bp.contactSubtitle(), 4,
                buildContactPageLayout(bp, baseUrl, contactContent));

        return site;
    }

    private PageLayoutDto buildHomeLayout(BlueprintDefinition bp, String baseUrl, List<Content> contents,
                                          Content heroContent, Content featuresContent, Content contactContent) {
        boolean isSidebarArchetype = "sidebar-directory".equals(bp.layoutArchetype());
        PageLayoutDto layout = new PageLayoutDto();
        layout.setContainerWidth("boxed");
        layout.setColumnSplit(isSidebarArchetype ? "67-33" : "100-0");
        layout.setMainRatio(isSidebarArchetype ? 67 : 100);
        layout.setSidebarRatio(isSidebarArchetype ? 33 : 0);

        layout.getZones().get("hero").add(navWidget(bp, baseUrl, "horizontal"));
        layout.getZones().get("hero").add(contentItem(heroContent));
        layout.getZones().get("hero").add(contentItem(featuresContent));

        layout.getZones().get("main").add(contentListWidget(bp.pageTitles().get(1) + " destacados", "", 6));
        if (!contents.isEmpty()) {
            Content first = contents.get(0);
            layout.getZones().get("main").add(contentItem(first));
        }

        if (isSidebarArchetype) {
            layout.getZones().get("sidebar").add(navWidget(bp, baseUrl, "vertical"));
            layout.getZones().get("sidebar").add(contentItem(contactContent));
        } else {
            layout.getZones().get("main").add(contentItem(contactContent));
        }

        layout.getZones().get("footer").add(footerWidget(bp));
        return layout;
    }

    private PageLayoutDto buildCatalogPageLayout(BlueprintDefinition bp, String baseUrl, List<Content> contents,
                                                 Content contactContent) {
        PageLayoutDto layout = new PageLayoutDto();
        layout.setContainerWidth("boxed");
        layout.setColumnSplit("67-33");
        layout.setMainRatio(67);
        layout.setSidebarRatio(33);

        layout.getZones().get("hero").add(navWidget(bp, baseUrl, "horizontal"));
        layout.getZones().get("hero").add(breadcrumbsWidget());
        layout.getZones().get("main").add(contentListWidget(bp.pageTitles().get(1), "", 12));
        for (Content c : contents) {
            layout.getZones().get("main").add(contentItem(c));
        }
        layout.getZones().get("sidebar").add(navWidget(bp, baseUrl, "vertical"));
        layout.getZones().get("sidebar").add(contentItem(contactContent));
        layout.getZones().get("footer").add(footerWidget(bp));
        return layout;
    }

    private PageLayoutDto buildSecondaryPageLayout(BlueprintDefinition bp, String baseUrl, Content featuresContent) {
        PageLayoutDto layout = new PageLayoutDto();
        layout.setContainerWidth("boxed");
        layout.setColumnSplit("100-0");
        layout.setMainRatio(100);
        layout.setSidebarRatio(0);

        layout.getZones().get("hero").add(navWidget(bp, baseUrl, "horizontal"));
        layout.getZones().get("hero").add(breadcrumbsWidget());
        layout.getZones().get("main").add(contentItem(featuresContent));
        layout.getZones().get("main").add(contentListWidget("Explora más", "", 6));
        layout.getZones().get("footer").add(footerWidget(bp));
        return layout;
    }

    private PageLayoutDto buildContactPageLayout(BlueprintDefinition bp, String baseUrl, Content contactContent) {
        PageLayoutDto layout = new PageLayoutDto();
        layout.setContainerWidth("boxed");
        layout.setColumnSplit("67-33");
        layout.setMainRatio(67);
        layout.setSidebarRatio(33);

        layout.getZones().get("hero").add(navWidget(bp, baseUrl, "horizontal"));
        layout.getZones().get("hero").add(breadcrumbsWidget());
        layout.getZones().get("main").add(contentItem(contactContent));
        layout.getZones().get("sidebar").add(navWidget(bp, baseUrl, "vertical"));
        layout.getZones().get("footer").add(footerWidget(bp));
        return layout;
    }

    private PageLayoutDto.LayoutItemDto contentItem(Content content) {
        return new PageLayoutDto.LayoutItemDto(content.getId(), "content", content.getTitle(), content.getCategory());
    }

    private Content ensureStructuredBlockContent(Site site,
                                                 UUID instanceId,
                                                 UUID authorId,
                                                 String slug,
                                                 String title,
                                                 String category,
                                                 String excerpt,
                                                 int orderIndex,
                                                 ContentStructureService.DefaultStructurePair pair,
                                                 Map<String, Object> data) {
        Optional<Content> existing = contentRepository.findBySiteIdAndInstanceIdAndSlugAndArchivedFalse(
                site.getId(), instanceId, slug);
        if (existing.isPresent()) {
            return existing.get();
        }
        Content c = new Content();
        c.setInstanceId(instanceId);
        c.setSiteId(site.getId());
        c.setAuthorId(authorId);
        c.setSlug(slug);
        c.setTitle(title);
        c.setCategory(category);
        c.setExcerpt(excerpt);
        c.setBody("");
        c.setStatus(Content.ContentStatus.PUBLISHED);
        c.setPublishedAt(LocalDateTime.now());
        c.setArchived(false);
        c.setOrderIndex(orderIndex);
        if (pair != null) {
            c.setStructureId(pair.structure().getId());
            c.setTemplateId(pair.template().getId());
        }
        c.setData(data);
        return contentRepository.save(c);
    }

    private Map<String, Object> buildHeroData(BlueprintDefinition bp, String baseUrl) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("etiqueta", bp.heroBadge());
        data.put("titulo", bp.heroTitle());
        data.put("subtitulo", bp.heroSubtitle());
        data.put("imagen_fondo", bp.heroImageUrl());
        data.put("cta_principal_texto", bp.primaryCtaLabel());
        data.put("cta_principal_url", baseUrl + "/" + bp.primaryCtaSlug());
        data.put("cta_secundario_texto", bp.secondaryCtaLabel());
        data.put("cta_secundario_url", baseUrl + "/" + bp.secondaryCtaSlug());
        return data;
    }

    private Map<String, Object> buildFeatureGridData(BlueprintDefinition bp) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("etiqueta", bp.verticalLabel());
        data.put("titulo", bp.name());
        data.put("subtitulo", "");
        List<Map<String, Object>> beneficios = new ArrayList<>();
        for (FeatureItem f : bp.features()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("metrica", f.stat());
            item.put("titulo", f.title());
            item.put("descripcion", f.description());
            beneficios.add(item);
        }
        data.put("beneficios", beneficios);
        return data;
    }

    private Map<String, Object> buildContactData(BlueprintDefinition bp, String baseUrl) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("titulo", bp.contactTitle());
        data.put("subtitulo", bp.contactSubtitle());
        data.put("horario", bp.contactHours());
        data.put("cta_texto", bp.primaryCtaLabel());
        data.put("cta_url", baseUrl + "/" + bp.primaryCtaSlug());
        return data;
    }

    private PageLayoutDto.LayoutItemDto navWidget(BlueprintDefinition bp, String baseUrl, String orientation) {
        PageLayoutDto.LayoutItemDto item = new PageLayoutDto.LayoutItemDto();
        item.setType("widget");
        item.setWidgetCode("site-nav");
        item.setTitle("vertical".equals(orientation) ? "Navegación Lateral" : "Barra de Navegación");
        item.setCategory("Navegación");
        Map<String, Object> cfg = new LinkedHashMap<>();
        cfg.put("orientation", orientation);
        cfg.put("showBrand", !"vertical".equals(orientation));
        if (!"vertical".equals(orientation)) {
            cfg.put("ctaLabel", bp.primaryCtaLabel());
            cfg.put("ctaUrl", baseUrl + "/" + bp.primaryCtaSlug());
        }
        item.setConfig(cfg);
        return item;
    }

    private PageLayoutDto.LayoutItemDto breadcrumbsWidget() {
        PageLayoutDto.LayoutItemDto item = new PageLayoutDto.LayoutItemDto();
        item.setType("widget");
        item.setWidgetCode("breadcrumbs-header");
        item.setTitle("Breadcrumbs y Cabecera");
        item.setCategory("Navegación");
        item.setConfig(Map.of("homeLabel", "Inicio", "showBreadcrumbs", true, "showDescription", true));
        return item;
    }

    private PageLayoutDto.LayoutItemDto contentListWidget(String title, String category, int limit) {
        PageLayoutDto.LayoutItemDto item = new PageLayoutDto.LayoutItemDto();
        item.setType("widget");
        item.setWidgetCode("content-list");
        item.setTitle("Listado Dinámico de Contenidos");
        item.setCategory("Contenido");
        item.setConfig(Map.of("title", title, "category", category, "limit", limit, "showExcerpt", true));
        return item;
    }

    private PageLayoutDto.LayoutItemDto footerWidget(BlueprintDefinition bp) {
        PageLayoutDto.LayoutItemDto item = new PageLayoutDto.LayoutItemDto();
        item.setType("widget");
        item.setWidgetCode("site-footer");
        item.setTitle("Pie de Página (Footer)");
        item.setCategory("Navegación");
        item.setConfig(Map.of("tagline", bp.tagline(), "showNavLinks", true));
        return item;
    }

    private void createPageIfMissing(Site site, UUID instanceId, UUID authorId, UUID pageTypeId,
                                     String slug, String title, String description, int orderIndex, PageLayoutDto layout) {
        if (pageRepository.findBySiteIdAndInstanceIdAndSlug(site.getId(), instanceId, slug).isPresent()) {
            return;
        }
        Page page = new Page();
        page.setInstanceId(instanceId);
        page.setSiteId(site.getId());
        page.setAuthorId(authorId);
        page.setPageTypeId(pageTypeId);
        page.setSlug(slug);
        page.setTitle(title);
        page.setDescription(description);
        page.setUrl("/public/" + site.getCode() + "/" + slug);
        page.setIsPublic(true);
        page.setIsPublished(true);
        page.setStatus(Page.PageStatus.PUBLISHED);
        page.setPublishedAt(LocalDateTime.now());
        page.setOrderIndex(orderIndex);
        try {
            page.setLayoutData(objectMapper.writeValueAsString(layout));
        } catch (Exception e) {
            throw new IllegalStateException("Error serializando layout de blueprint: " + e.getMessage(), e);
        }
        pageRepository.save(page);
    }

    private UUID resolveOrganizationId(UUID instanceId, UUID candidate) {
        if (candidate != null) return candidate;
        return siteRepository.findByInstanceId(instanceId).stream()
                .map(Site::getOrganizationId)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(instanceId);
    }

    private UUID resolveDefaultPageTypeId(UUID instanceId) {
        List<PageType> types = pageTypeRepository.findAvailableForInstance(instanceId);
        if (types == null || types.isEmpty()) {
            types = pageTypeRepository.findByInstanceIdIsNullAndIsActiveTrue();
        }
        if (types == null || types.isEmpty()) return null;
        return types.stream()
                .filter(pt -> pt.getCode() != null && ("content".equalsIgnoreCase(pt.getCode()) || "standard".equalsIgnoreCase(pt.getCode())))
                .findFirst()
                .orElse(types.get(0))
                .getId();
    }

    private String normalizeCode(String raw) {
        String norm = Normalizer.normalize(raw == null ? "sitio" : raw, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase()
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        return norm.isBlank() ? "sitio" : norm;
    }
}
