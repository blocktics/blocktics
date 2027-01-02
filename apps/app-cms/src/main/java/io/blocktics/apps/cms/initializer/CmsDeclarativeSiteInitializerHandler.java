package io.blocktics.apps.cms.initializer;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.cms.domain.CmsDisplayTemplate;
import io.blocktics.apps.cms.domain.CmsMedia;
import io.blocktics.apps.cms.domain.Content;
import io.blocktics.apps.cms.domain.ContentStructure;
import io.blocktics.apps.cms.domain.ContentTemplate;
import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.PageType;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.domain.VisibilityWindow;
import io.blocktics.apps.cms.dto.PageLayoutDto;
import io.blocktics.apps.cms.dto.PageSeo;
import io.blocktics.apps.cms.initializer.CmsInitializerSpecs.*;
import io.blocktics.apps.cms.repository.CmsDisplayTemplateRepository;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.repository.ContentStructureRepository;
import io.blocktics.apps.cms.repository.ContentTemplateRepository;
import io.blocktics.apps.cms.repository.PageRepository;
import io.blocktics.apps.cms.repository.PageTypeRepository;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.apps.cms.service.CmsMediaService;
import io.blocktics.apps.cms.service.ContentStructureService;
import io.blocktics.platform.api.ObjectProvisioningAPI;
import io.blocktics.platform.api.WorkflowProvisioningAPI;
import io.blocktics.platform.initializer.InitializerContext;
import io.blocktics.platform.initializer.SiteInitializerHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Handler declarativo de CMS (estilo Liferay Site Initializer) que aprovisiona un sitio completo:
 *   1. {@code site.json}              → crea/actualiza el {@link Site}
 *   2. {@code display-templates.json} → registra plantillas ADT personalizadas (opcional)
 *   3. {@code objects.json}           → crea y publica Objetos Dinámicos y sus relaciones (opcional)
 *   4. {@code workflows.json}         → crea Flujos de Trabajo ligados a esos objetos (opcional)
 *   5. {@code object-entries.json}    → inserta registros iniciales en los objetos (opcional)
 *   6. {@code contents.json}          → crea contenidos publicados y los indexa por {@code slug}
 *   7. {@code pages.json}             → crea las páginas con sus zonas, widgets y referencias a contenidos
 *   (después de objetos, flujos y tableros) {@code roles.json} → roles de negocio con sus permisos (ADR-0057)
 *
 * Objetos, flujos y registros son "solo crea lo que falta": nunca se modifican si ya existen
 * (aunque se aplique con {@code refreshExisting}), porque se editan desde el panel.
 *
 * Busca los archivos primero en {@code ctx.initializerDir()} (directorio externo montado en Docker)
 * y, si no existen allí, en el classpath bajo {@code initializers/<blueprintId>/}.
 *
 * Multi-sitio: {@link #perSite()} hace que la plataforma lo ejecute una vez por carpeta de sitio. Las
 * referencias por código ({@code displayTemplateCode}, {@code structureCode}, {@code templateCode}) que
 * no están en los archivos del sitio se buscan en la instancia, así un sitio puede usar lo que declaró
 * otro aplicado antes (p. ej. el portal).
 */
@Component
public class CmsDeclarativeSiteInitializerHandler implements SiteInitializerHandler {

    private static final Logger log = LoggerFactory.getLogger(CmsDeclarativeSiteInitializerHandler.class);

    public static final String HANDLER_ID = "cms:declarative-site";

    private static final String SITE_FILE = "site.json";
    private static final String MEDIA_FILE = "media.json";
    private static final String MEDIA_DIR = "media";
    private static final String MEDIA_REF_PREFIX = "media:";
    private static final Pattern MEDIA_INLINE_PATTERN = Pattern.compile("media:([A-Za-z0-9._/\\-]+)");
    private static final String DISPLAY_TEMPLATES_FILE = "display-templates.json";
    private static final String STRUCTURES_FILE = "structures.json";
    private static final String CONTENT_TEMPLATES_FILE = "content-templates.json";
    private static final String CONTENTS_FILE = "contents.json";
    private static final String PAGES_FILE = "pages.json";
    private static final String OBJECTS_FILE = "objects.json";
    private static final String WORKFLOWS_FILE = "workflows.json";
    private static final String OBJECT_ENTRIES_FILE = "object-entries.json";
    private static final String DASHBOARDS_FILE = "dashboards.json";
    /** ADR-0057 §8: roles de negocio; después de objetos, flujos y tableros, cuyos permisos usa. */
    private static final String ROLES_FILE = "roles.json";

    private final SiteRepository siteRepository;
    private final CmsDisplayTemplateRepository displayTemplateRepository;
    private final ContentRepository contentRepository;
    private final PageRepository pageRepository;
    private final PageTypeRepository pageTypeRepository;
    private final ContentStructureRepository structureRepository;
    private final ContentTemplateRepository contentTemplateRepository;
    private final ContentStructureService structureService;
    // Se resuelven al usarse (no al construir el bean) para no depender del orden de arranque
    private final Supplier<ObjectProvisioningAPI> objectProvisioning;
    private final Supplier<WorkflowProvisioningAPI> workflowProvisioning;
    private final Supplier<CmsMediaService> mediaService;
    private final ObjectMapper objectMapper;
    private io.blocktics.apps.cms.service.CmsI18nService i18nService;

    /** Traducciones declaradas en contents.json/pages.json (opcional: sin el servicio se omiten). */
    @Autowired(required = false)
    void setI18nService(io.blocktics.apps.cms.service.CmsI18nService i18nService) {
        this.i18nService = i18nService;
    }

    public CmsDeclarativeSiteInitializerHandler(SiteRepository siteRepository,
                                                CmsDisplayTemplateRepository displayTemplateRepository,
                                                ContentRepository contentRepository,
                                                PageRepository pageRepository,
                                                PageTypeRepository pageTypeRepository) {
        this(siteRepository, displayTemplateRepository, contentRepository, pageRepository, pageTypeRepository,
             null, null, null);
    }

    public CmsDeclarativeSiteInitializerHandler(SiteRepository siteRepository,
                                                CmsDisplayTemplateRepository displayTemplateRepository,
                                                ContentRepository contentRepository,
                                                PageRepository pageRepository,
                                                PageTypeRepository pageTypeRepository,
                                                ContentStructureRepository structureRepository,
                                                ContentTemplateRepository contentTemplateRepository,
                                                ContentStructureService structureService) {
        this(siteRepository, displayTemplateRepository, contentRepository, pageRepository, pageTypeRepository,
             structureRepository, contentTemplateRepository, structureService,
             (ObjectProvisioningAPI) null, (WorkflowProvisioningAPI) null);
    }

    @Autowired
    public CmsDeclarativeSiteInitializerHandler(SiteRepository siteRepository,
                                                CmsDisplayTemplateRepository displayTemplateRepository,
                                                ContentRepository contentRepository,
                                                PageRepository pageRepository,
                                                PageTypeRepository pageTypeRepository,
                                                ContentStructureRepository structureRepository,
                                                ContentTemplateRepository contentTemplateRepository,
                                                ContentStructureService structureService,
                                                ObjectProvider<ObjectProvisioningAPI> objectProvisioningProvider,
                                                ObjectProvider<WorkflowProvisioningAPI> workflowProvisioningProvider,
                                                ObjectProvider<CmsMediaService> mediaServiceProvider) {
        this(siteRepository, displayTemplateRepository, contentRepository, pageRepository, pageTypeRepository,
             structureRepository, contentTemplateRepository, structureService,
             (Supplier<ObjectProvisioningAPI>) () -> objectProvisioningProvider != null ? objectProvisioningProvider.getIfAvailable() : null,
             (Supplier<WorkflowProvisioningAPI>) () -> workflowProvisioningProvider != null ? workflowProvisioningProvider.getIfAvailable() : null,
             (Supplier<CmsMediaService>) () -> mediaServiceProvider != null ? mediaServiceProvider.getIfAvailable() : null);
    }

    public CmsDeclarativeSiteInitializerHandler(SiteRepository siteRepository,
                                                CmsDisplayTemplateRepository displayTemplateRepository,
                                                ContentRepository contentRepository,
                                                PageRepository pageRepository,
                                                PageTypeRepository pageTypeRepository,
                                                ContentStructureRepository structureRepository,
                                                ContentTemplateRepository contentTemplateRepository,
                                                ContentStructureService structureService,
                                                ObjectProvisioningAPI objectProvisioning,
                                                WorkflowProvisioningAPI workflowProvisioning) {
        this(siteRepository, displayTemplateRepository, contentRepository, pageRepository, pageTypeRepository,
             structureRepository, contentTemplateRepository, structureService,
             (Supplier<ObjectProvisioningAPI>) () -> objectProvisioning,
             (Supplier<WorkflowProvisioningAPI>) () -> workflowProvisioning,
             (Supplier<CmsMediaService>) () -> null);
    }

    public CmsDeclarativeSiteInitializerHandler(SiteRepository siteRepository,
                                                CmsDisplayTemplateRepository displayTemplateRepository,
                                                ContentRepository contentRepository,
                                                PageRepository pageRepository,
                                                PageTypeRepository pageTypeRepository,
                                                ContentStructureRepository structureRepository,
                                                ContentTemplateRepository contentTemplateRepository,
                                                ContentStructureService structureService,
                                                ObjectProvisioningAPI objectProvisioning,
                                                WorkflowProvisioningAPI workflowProvisioning,
                                                CmsMediaService mediaService) {
        this(siteRepository, displayTemplateRepository, contentRepository, pageRepository, pageTypeRepository,
             structureRepository, contentTemplateRepository, structureService,
             (Supplier<ObjectProvisioningAPI>) () -> objectProvisioning,
             (Supplier<WorkflowProvisioningAPI>) () -> workflowProvisioning,
             (Supplier<CmsMediaService>) () -> mediaService);
    }

    private CmsDeclarativeSiteInitializerHandler(SiteRepository siteRepository,
                                                 CmsDisplayTemplateRepository displayTemplateRepository,
                                                 ContentRepository contentRepository,
                                                 PageRepository pageRepository,
                                                 PageTypeRepository pageTypeRepository,
                                                 ContentStructureRepository structureRepository,
                                                 ContentTemplateRepository contentTemplateRepository,
                                                 ContentStructureService structureService,
                                                 Supplier<ObjectProvisioningAPI> objectProvisioning,
                                                 Supplier<WorkflowProvisioningAPI> workflowProvisioning,
                                                 Supplier<CmsMediaService> mediaService) {
        this.objectProvisioning = objectProvisioning;
        this.workflowProvisioning = workflowProvisioning;
        this.mediaService = mediaService;
        this.siteRepository = siteRepository;
        this.displayTemplateRepository = displayTemplateRepository;
        this.contentRepository = contentRepository;
        this.pageRepository = pageRepository;
        this.pageTypeRepository = pageTypeRepository;
        this.structureRepository = structureRepository;
        this.contentTemplateRepository = contentTemplateRepository;
        this.structureService = structureService;
        this.objectMapper = new ObjectMapper();
    }

    @Override
    public String id() {
        return HANDLER_ID;
    }

    @Override
    public String version() {
        return "1.0.0";
    }

    @Override
    public int order() {
        return 50;
    }

    /** En un initializer multi-sitio se aplica una vez por carpeta de sitio. */
    @Override
    public boolean perSite() {
        return true;
    }

    @Override
    public boolean supports(InitializerContext ctx) {
        return resourceExists(ctx, SITE_FILE);
    }

    @Override
    @Transactional
    public void initialize(InitializerContext ctx) {
        UUID instanceId = ctx.instanceId();
        UUID authorId = resolveAuthorId(ctx);

        SiteSpec siteSpec = readResource(ctx, SITE_FILE, new TypeReference<SiteSpec>() {})
                .orElseThrow(() -> new IllegalStateException("site.json no encontrado para inicializar CMS"));

        // 1. Crear o reutilizar Site
        Site site = ensureSite(ctx, siteSpec);
        log.info("Site inicializado: code='{}', id={} (instance={})", site.getCode(), site.getId(), instanceId);

        // 1.5 Importar documentos y multimedia (media.json y carpeta media/) y resolver referencias media:... en site.config
        Map<String, String> mediaUrlsByKey = ensureMedia(ctx, site);
        if (!mediaUrlsByKey.isEmpty() && site.getConfig() != null && !site.getConfig().isEmpty()) {
            @SuppressWarnings("unchecked")
            Map<String, Object> resolvedCfg = (Map<String, Object>) resolveMediaRefsInObject(site.getConfig(), mediaUrlsByKey);
            if (!Objects.equals(resolvedCfg, site.getConfig())) {
                site.setConfig(resolvedCfg);
                site = siteRepository.save(site);
            }
        }

        // 2. Registrar ADTs personalizados opcionales
        Map<String, UUID> adtByCode = ensureDisplayTemplates(ctx, site);

        // 2.5 Asegurar estructuras/plantillas globales integradas + declarativas opcionales
        boolean refreshBuiltIns = Boolean.TRUE.equals(ctx.attributes().get("refreshExisting"));
        Map<String, ContentStructureService.DefaultStructurePair> builtInPairs = structureService != null
                ? structureService.ensureBuiltInStructuresAndTemplates(instanceId, refreshBuiltIns)
                : Map.of();
        ContentStructureService.DefaultStructurePair defaultStructurePair =
                builtInPairs.get(ContentStructureService.DEFAULT_STRUCTURE_CODE);
        Map<String, ContentStructure> structuresByCode = ensureStructures(ctx, site, builtInPairs);
        Map<String, ContentTemplate> contentTemplatesByCode = ensureContentTemplates(ctx, site, structuresByCode, builtInPairs);

        // 2.6 Micro-apps (ADR-0055): objetos dinámicos, flujos y registros iniciales
        int objectsCreated = ensureObjects(ctx, site);
        int workflowsCreated = ensureWorkflows(ctx, site);
        int entriesInserted = ensureObjectEntries(ctx, site);
        int dashboardsCreated = ensureDashboards(ctx);
        ensureRoles(ctx);

        // 3. Crear contenidos base (siempre con estructura, plantilla y data JSON) y mapear slug -> Content
        Map<String, Content> contentsBySlug = ensureContents(ctx, site, authorId, defaultStructurePair, builtInPairs, structuresByCode, contentTemplatesByCode, mediaUrlsByKey);

        // 4. Crear páginas con layout JSON (widgets + contenidos resueltos por slug)
        int pagesCreated = ensurePages(ctx, site, authorId, adtByCode, contentsBySlug, mediaUrlsByKey);

        log.info("CmsDeclarativeSiteInitializerHandler completado para sitio '{}': {} medios, {} ADTs, {} objetos nuevos, {} flujos nuevos, "
                        + "{} registros nuevos, {} tableros nuevos, {} contenidos, {} páginas",
                site.getCode(), mediaUrlsByKey.size(), adtByCode.size(), objectsCreated, workflowsCreated, entriesInserted,
                dashboardsCreated, contentsBySlug.size(), pagesCreated);
    }

    /**
     * {@code supportedLocales} de site.json como texto separado por comas (máx. 255), o {@code null} si no se
     * declara. El idioma principal ({@code locale}) se agrega si falta.
     */
    static String supportedLocalesOf(SiteSpec spec) {
        if (spec.supportedLocales() == null || spec.supportedLocales().isEmpty()) return null;
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        if (spec.locale() != null && !spec.locale().isBlank()) set.add(spec.locale().trim());
        for (String l : spec.supportedLocales()) {
            if (l != null && l.trim().matches("^[A-Za-z]{2,3}([-_][A-Za-z0-9]{2,8})?$")) set.add(l.trim());
        }
        String joined = String.join(",", set);
        return joined.isEmpty() ? null : (joined.length() > 255 ? joined.substring(0, 255) : joined);
    }

    private Site ensureSite(InitializerContext ctx, SiteSpec spec) {
        if (spec.theme() != null) {
            for (String warning : io.blocktics.apps.cms.dto.SiteThemeConfig.validate(spec.theme())) {
                log.warn("site.json ({}): {}", spec.code(), warning);
            }
        }
        UUID instanceId = ctx.instanceId();
        String code = (spec.code() != null && !spec.code().isBlank()) ? spec.code().trim().toLowerCase() : "main";
        UUID organizationId = resolveOrganizationId(ctx);

        Optional<Site> existing = siteRepository.findByOrganizationIdAndCode(organizationId, code);
        if (existing.isEmpty()) {
            existing = siteRepository.findByInstanceId(instanceId).stream()
                    .filter(s -> code.equalsIgnoreCase(s.getCode()))
                    .findFirst();
        }
        boolean markAsDefault = Boolean.TRUE.equals(spec.isDefault())
                || siteRepository.findByInstanceId(instanceId).isEmpty();

        if (existing.isPresent()) {
            Site current = existing.get();
            Map<String, Object> cfg = current.getConfig() != null
                    ? new LinkedHashMap<>(current.getConfig())
                    : new LinkedHashMap<>();
            boolean changed = false;
            if (spec.theme() != null && !spec.theme().isEmpty()) {
                cfg.put("theme", spec.theme());
                changed = true;
            }
            String supported = supportedLocalesOf(spec);
            if (supported != null && !supported.equals(current.getSupportedLocales())) {
                current.setSupportedLocales(supported);
                changed = true;
            }
            if (Boolean.TRUE.equals(spec.isDefault())) {
                clearDefaultFlagOnOtherSites(instanceId, current.getId());
                cfg.put("isDefault", true);
                changed = true;
            }
            if (spec.homePageSlug() != null && !spec.homePageSlug().isBlank()) {
                cfg.put("homePageSlug", spec.homePageSlug().trim());
                changed = true;
            }
            if (spec.themeTranslations() != null) {
                cfg.put("themeI18n", spec.themeTranslations());
                changed = true;
            }
            if (changed) {
                current.setConfig(cfg);
                return siteRepository.save(current);
            }
            return current;
        }

        if (markAsDefault) {
            clearDefaultFlagOnOtherSites(instanceId, null);
        }

        Site site = new Site();
        site.setInstanceId(instanceId);
        site.setOrganizationId(organizationId);
        site.setCode(code);
        site.setName(firstNonBlank(spec.name(), ctx.siteName()));
        site.setDomain(firstNonBlank(spec.domain(), ctx.domain()));
        site.setDescription(spec.description());
        site.setLocale(truncateLocale(firstNonBlank(spec.locale(), ctx.locale(), "es-CO")));
        String supported = supportedLocalesOf(spec);
        if (supported != null) {
            site.setSupportedLocales(supported);
        }
        site.setStatus(Site.SiteStatus.ACTIVE);
        Map<String, Object> cfg = new LinkedHashMap<>();
        if (spec.theme() != null && !spec.theme().isEmpty()) {
            cfg.put("theme", spec.theme());
        }
        if (markAsDefault) {
            cfg.put("isDefault", true);
        }
        if (spec.homePageSlug() != null && !spec.homePageSlug().isBlank()) {
            cfg.put("homePageSlug", spec.homePageSlug().trim());
        }
        if (spec.themeTranslations() != null && !spec.themeTranslations().isEmpty()) {
            cfg.put("themeI18n", spec.themeTranslations());
        }
        if (!cfg.isEmpty()) {
            site.setConfig(cfg);
        }
        return siteRepository.save(site);
    }

    private void clearDefaultFlagOnOtherSites(UUID instanceId, UUID exceptSiteId) {
        List<Site> others = siteRepository.findByInstanceId(instanceId);
        if (others == null) {
            return;
        }
        for (Site other : others) {
            if (exceptSiteId != null && exceptSiteId.equals(other.getId())) {
                continue;
            }
            if (other.getConfig() != null && Boolean.TRUE.equals(other.getConfig().get("isDefault"))) {
                Map<String, Object> updated = new LinkedHashMap<>(other.getConfig());
                updated.put("isDefault", false);
                other.setConfig(updated);
                siteRepository.save(other);
            }
        }
    }

    /**
     * Importa archivos declarados en {@code media.json} y/o presentes en la carpeta {@code media/}
     * a la biblioteca de Documentos y Multimedia ({@link CmsMediaService}) de forma idempotente.
     * Devuelve un mapa {@code clave_normalizada -> url_publica} para resolver referencias {@code media:...}.
     */
    private Map<String, String> ensureMedia(InitializerContext ctx, Site site) {
        Map<String, String> urlsByKey = new LinkedHashMap<>();
        CmsMediaService service = this.mediaService != null ? this.mediaService.get() : null;
        boolean refreshExisting = Boolean.TRUE.equals(ctx.attributes().get("refreshExisting"));

        List<MediaSpec> specs = readResource(ctx, MEDIA_FILE, new TypeReference<List<MediaSpec>>() {})
                .orElse(List.of());
        Set<String> importedRelativePaths = new HashSet<>();

        for (MediaSpec spec : specs) {
            if (spec == null || spec.file() == null || spec.file().isBlank()) continue;
            if (service == null) {
                log.warn("{} presente pero CmsMediaService no está disponible — se omiten los medios", MEDIA_FILE);
                return urlsByKey;
            }
            String relPath = normalizeMediaRelativePath(spec.file());
            byte[] bytes = readBinaryResource(ctx, relPath)
                    .orElseGet(() -> readBinaryResource(ctx, MEDIA_DIR + "/" + relPath).orElse(null));
            if (bytes == null) {
                log.warn("Archivo de medio '{}' declarado en {} no encontrado — se omite", spec.file(), MEDIA_FILE);
                continue;
            }
            String fileName = Path.of(relPath).getFileName().toString();
            UUID targetSiteId = Boolean.TRUE.equals(spec.shared()) ? null : site.getId();
            String sourceKey = firstNonBlank(spec.code(), fileName);
            try {
                CmsMedia saved = service.importFromInitializer(
                        ctx.instanceId(), targetSiteId, sourceKey, fileName, spec.altText(), bytes, refreshExisting);
                registerMediaKeys(urlsByKey, spec.code(), fileName, relPath, saved.getUrl());
                importedRelativePaths.add(fileName.toLowerCase(Locale.ROOT));
                importedRelativePaths.add(relPath.toLowerCase(Locale.ROOT));
            } catch (Exception e) {
                log.warn("No se pudo importar el medio '{}': {}", spec.file(), e.getMessage());
            }
        }

        // Auto-descubrimiento de archivos en la carpeta media/ del filesystem (si existe)
        Optional<Path> mediaDirOpt = ctx.resolveResource(MEDIA_DIR);
        if (mediaDirOpt.isPresent() && Files.isDirectory(mediaDirOpt.get())) {
            if (service == null) {
                log.warn("Carpeta '{}' presente pero CmsMediaService no está disponible — se omiten los medios", MEDIA_DIR);
                return urlsByKey;
            }
            Path mediaDir = mediaDirOpt.get();
            try (Stream<Path> walk = Files.walk(mediaDir, 3)) {
                List<Path> files = walk.filter(Files::isRegularFile).sorted().toList();
                for (Path file : files) {
                    String relUnderMedia = mediaDir.relativize(file).toString().replace('\\', '/');
                    String fileName = file.getFileName().toString();
                    if (importedRelativePaths.contains(fileName.toLowerCase(Locale.ROOT))
                            || importedRelativePaths.contains((MEDIA_DIR + "/" + relUnderMedia).toLowerCase(Locale.ROOT))
                            || importedRelativePaths.contains(relUnderMedia.toLowerCase(Locale.ROOT))) {
                        continue;
                    }
                    try {
                        byte[] bytes = Files.readAllBytes(file);
                        if (CmsMediaService.detectFile(fileName, bytes) == null) {
                            continue;
                        }
                        CmsMedia saved = service.importFromInitializer(
                                ctx.instanceId(), site.getId(), relUnderMedia, fileName, null, bytes, refreshExisting);
                        registerMediaKeys(urlsByKey, null, fileName, MEDIA_DIR + "/" + relUnderMedia, saved.getUrl());
                        registerMediaKeys(urlsByKey, relUnderMedia, fileName, relUnderMedia, saved.getUrl());
                    } catch (Exception e) {
                        log.warn("No se pudo auto-importar el medio '{}': {}", relUnderMedia, e.getMessage());
                    }
                }
            } catch (IOException e) {
                log.warn("Error escaneando carpeta '{}' del initializer: {}", mediaDir, e.getMessage());
            }
        }
        return urlsByKey;
    }

    private void registerMediaKeys(Map<String, String> urlsByKey, String code, String fileName, String relPath, String url) {
        if (url == null || url.isBlank()) return;
        if (code != null && !code.isBlank()) {
            urlsByKey.put(CmsMediaService.normalizeSourceKey(code), url);
        }
        if (fileName != null && !fileName.isBlank()) {
            urlsByKey.putIfAbsent(CmsMediaService.normalizeSourceKey(fileName), url);
        }
        if (relPath != null && !relPath.isBlank()) {
            String normRel = CmsMediaService.normalizeSourceKey(relPath);
            urlsByKey.putIfAbsent(normRel, url);
            if (normRel.startsWith(MEDIA_DIR + "/")) {
                urlsByKey.putIfAbsent(normRel.substring((MEDIA_DIR + "/").length()), url);
            }
        }
    }

    private String normalizeMediaRelativePath(String raw) {
        String file = raw.trim().replace('\\', '/');
        while (file.startsWith("/")) file = file.substring(1);
        if (file.contains("..") || file.contains(":")) {
            throw new IllegalArgumentException(MEDIA_FILE + ": 'file' debe ser una ruta relativa dentro del initializer: " + raw);
        }
        return file;
    }

    private Optional<byte[]> readBinaryResource(InitializerContext ctx, String relativePath) {
        Optional<Path> fsPath = ctx.resolveResource(relativePath);
        if (fsPath.isPresent() && Files.isRegularFile(fsPath.get())) {
            try {
                return Optional.of(Files.readAllBytes(fsPath.get()));
            } catch (IOException e) {
                throw new IllegalStateException("Error leyendo archivo binario " + fsPath.get() + ": " + e.getMessage(), e);
            }
        }
        Optional<ClassPathResource> cp = resolveClasspathResource(ctx, relativePath);
        if (cp.isPresent() && cp.get().exists()) {
            try (InputStream in = cp.get().getInputStream()) {
                return Optional.of(in.readAllBytes());
            } catch (IOException e) {
                throw new IllegalStateException("Error leyendo recurso binario classpath:" + cp.get().getPath() + ": " + e.getMessage(), e);
            }
        }
        return Optional.empty();
    }

    /** Resuelve {@code media:<clave>} en un valor individual o dentro de un texto HTML. */
    private String resolveMediaRef(String value, Map<String, String> mediaUrlsByKey) {
        if (value == null || mediaUrlsByKey == null || mediaUrlsByKey.isEmpty() || !value.contains(MEDIA_REF_PREFIX)) {
            return value;
        }
        String trimmed = value.trim();
        if (trimmed.startsWith(MEDIA_REF_PREFIX)) {
            String key = CmsMediaService.normalizeSourceKey(trimmed.substring(MEDIA_REF_PREFIX.length()));
            String resolved = mediaUrlsByKey.get(key);
            if (resolved != null) {
                return resolved;
            }
        }
        Matcher m = MEDIA_INLINE_PATTERN.matcher(value);
        StringBuilder sb = new StringBuilder();
        boolean found = false;
        while (m.find()) {
            String key = CmsMediaService.normalizeSourceKey(m.group(1));
            String resolved = mediaUrlsByKey.get(key);
            if (resolved != null) {
                m.appendReplacement(sb, Matcher.quoteReplacement(resolved));
                found = true;
            }
        }
        if (!found) {
            return value;
        }
        m.appendTail(sb);
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private Object resolveMediaRefsInObject(Object value, Map<String, String> mediaUrlsByKey) {
        if (value == null || mediaUrlsByKey == null || mediaUrlsByKey.isEmpty()) {
            return value;
        }
        if (value instanceof String s) {
            return resolveMediaRef(s, mediaUrlsByKey);
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> copy = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                copy.put(String.valueOf(entry.getKey()), resolveMediaRefsInObject(entry.getValue(), mediaUrlsByKey));
            }
            return copy;
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list.size());
            for (Object item : list) {
                copy.add(resolveMediaRefsInObject(item, mediaUrlsByKey));
            }
            return copy;
        }
        return value;
    }

    private Map<String, UUID> ensureDisplayTemplates(InitializerContext ctx, Site site) {
        Map<String, UUID> byCode = new HashMap<>();
        List<DisplayTemplateSpec> specs = readResource(ctx, DISPLAY_TEMPLATES_FILE, new TypeReference<List<DisplayTemplateSpec>>() {})
                .orElse(List.of());

        // Con refreshExisting se actualiza el cuerpo de las plantillas ya creadas, igual que contenidos y páginas.
        boolean refreshExisting = Boolean.TRUE.equals(ctx.attributes().get("refreshExisting"));
        for (DisplayTemplateSpec spec : specs) {
            if (spec.code() == null || spec.code().isBlank() || spec.widgetCode() == null || spec.templateBody() == null) {
                continue;
            }
            String code = spec.code().trim().toLowerCase();
            if (displayTemplateRepository.existsByInstanceIdAndCode(ctx.instanceId(), code)) {
                displayTemplateRepository.findByInstanceIdAndWidgetCodeOrderByNameAsc(ctx.instanceId(), spec.widgetCode().trim().toLowerCase())
                        .stream()
                        .filter(t -> code.equals(t.getCode()))
                        .findFirst()
                        .ifPresent(t -> {
                            if (refreshExisting) {
                                t.setName(firstNonBlank(spec.name(), code));
                                t.setDescription(spec.description());
                                t.setTemplateBody(spec.templateBody());
                                t.setIsDefault(Boolean.TRUE.equals(spec.isDefault()));
                                displayTemplateRepository.save(t);
                            }
                            byCode.put(code, t.getId());
                        });
                continue;
            }

            CmsDisplayTemplate entity = new CmsDisplayTemplate();
            entity.setInstanceId(ctx.instanceId());
            entity.setSiteId(site.getId());
            entity.setWidgetCode(spec.widgetCode().trim().toLowerCase());
            entity.setCode(code);
            entity.setName(firstNonBlank(spec.name(), code));
            entity.setDescription(spec.description());
            entity.setTemplateBody(spec.templateBody());
            entity.setIsDefault(Boolean.TRUE.equals(spec.isDefault()));
            entity.setIsActive(true);
            CmsDisplayTemplate saved = displayTemplateRepository.save(entity);
            byCode.put(code, saved.getId());
        }
        return byCode;
    }

    private Map<String, ContentStructure> ensureStructures(InitializerContext ctx,
                                                           Site site,
                                                           Map<String, ContentStructureService.DefaultStructurePair> builtInPairs) {
        Map<String, ContentStructure> byCode = new LinkedHashMap<>();
        if (builtInPairs != null) {
            for (ContentStructureService.DefaultStructurePair pair : builtInPairs.values()) {
                if (pair != null && pair.structure() != null) {
                    byCode.put(pair.structure().getCode(), pair.structure());
                }
            }
        }
        if (structureRepository == null) {
            return byCode;
        }

        List<StructureSpec> specs = readResource(ctx, STRUCTURES_FILE, new TypeReference<List<StructureSpec>>() {})
                .orElse(List.of());
        for (StructureSpec spec : specs) {
            if (spec.code() == null || spec.code().isBlank() || spec.fields() == null || spec.fields().isEmpty()) {
                continue;
            }
            String code = spec.code().trim().toLowerCase();
            Optional<ContentStructure> existing = structureRepository.findByInstanceIdAndCode(ctx.instanceId(), code);
            if (existing.isPresent()) {
                byCode.put(code, existing.get());
                continue;
            }
            ContentStructure entity = new ContentStructure();
            entity.setInstanceId(ctx.instanceId());
            entity.setSiteId(Boolean.TRUE.equals(spec.global()) ? null : site.getId());
            entity.setCode(code);
            entity.setName(firstNonBlank(spec.name(), code));
            entity.setDescription(spec.description());
            entity.setFields(spec.fields());
            entity.setIsActive(true);
            byCode.put(code, structureRepository.save(entity));
        }
        return byCode;
    }

    private Map<String, ContentTemplate> ensureContentTemplates(InitializerContext ctx,
                                                                Site site,
                                                                Map<String, ContentStructure> structuresByCode,
                                                                Map<String, ContentStructureService.DefaultStructurePair> builtInPairs) {
        Map<String, ContentTemplate> byCode = new LinkedHashMap<>();
        if (builtInPairs != null) {
            for (ContentStructureService.DefaultStructurePair pair : builtInPairs.values()) {
                if (pair != null && pair.template() != null) {
                    byCode.put(pair.template().getCode(), pair.template());
                }
            }
        }
        if (contentTemplateRepository == null) {
            return byCode;
        }

        List<ContentTemplateSpec> specs = readResource(ctx, CONTENT_TEMPLATES_FILE, new TypeReference<List<ContentTemplateSpec>>() {})
                .orElse(List.of());
        for (ContentTemplateSpec spec : specs) {
            if (spec.code() == null || spec.code().isBlank() || spec.templateBody() == null || spec.templateBody().isBlank()) {
                continue;
            }
            String code = spec.code().trim().toLowerCase();
            if (contentTemplateRepository.existsByInstanceIdAndCode(ctx.instanceId(), code)) {
                contentTemplateRepository.findByInstanceIdOrderByNameAsc(ctx.instanceId()).stream()
                        .filter(t -> code.equalsIgnoreCase(t.getCode()))
                        .findFirst()
                        .ifPresent(t -> byCode.put(code, t));
                continue;
            }
            String structCode = spec.structureCode() != null ? spec.structureCode().trim().toLowerCase() : ContentStructureService.DEFAULT_STRUCTURE_CODE;
            ContentStructure structure = structuresByCode.get(structCode);
            if (structure == null) {
                continue;
            }
            ContentTemplate entity = new ContentTemplate();
            entity.setInstanceId(ctx.instanceId());
            entity.setSiteId(Boolean.TRUE.equals(spec.global()) ? null : site.getId());
            entity.setStructureId(structure.getId());
            entity.setCode(code);
            entity.setName(firstNonBlank(spec.name(), code));
            entity.setDescription(spec.description());
            entity.setTemplateBody(spec.templateBody());
            entity.setIsDefault(Boolean.TRUE.equals(spec.isDefault()));
            entity.setIsActive(true);
            byCode.put(code, contentTemplateRepository.save(entity));
        }
        return byCode;
    }

    private Map<String, Content> ensureContents(InitializerContext ctx,
                                                Site site,
                                                UUID authorId,
                                                ContentStructureService.DefaultStructurePair defaultPair,
                                                Map<String, ContentStructureService.DefaultStructurePair> builtInPairs,
                                                Map<String, ContentStructure> structuresByCode,
                                                Map<String, ContentTemplate> contentTemplatesByCode,
                                                Map<String, String> mediaUrlsByKey) {
        Map<String, Content> bySlug = new LinkedHashMap<>();
        List<ContentSpec> specs = readResource(ctx, CONTENTS_FILE, new TypeReference<List<ContentSpec>>() {})
                .orElse(List.of());

        boolean refreshExisting = Boolean.TRUE.equals(ctx.attributes().get("refreshExisting"));
        int idx = 0;
        for (ContentSpec spec : specs) {
            if (Boolean.TRUE.equals(spec.demoOnly()) && !ctx.loadDemoData()) {
                continue;
            }
            if (spec.slug() == null || spec.slug().isBlank() || spec.title() == null) {
                continue;
            }
            String slug = spec.slug().trim().toLowerCase();
            Optional<Content> existing = contentRepository.findBySiteIdAndInstanceIdAndSlugAndArchivedFalse(
                    site.getId(), ctx.instanceId(), slug);
            if (existing.isPresent() && !refreshExisting) {
                bySlug.put(slug, existing.get());
                continue;
            }

            Content content = existing.orElseGet(Content::new);
            content.setInstanceId(ctx.instanceId());
            content.setSiteId(site.getId());
            content.setAuthorId(authorId);
            content.setSlug(slug);
            content.setTitle(spec.title().trim());
            content.setCategory(spec.category());
            content.setExcerpt(spec.excerpt());
            content.setBody(spec.body() != null ? resolveMediaRef(spec.body(), mediaUrlsByKey) : "");
            content.setFeaturedImageUrl(resolveMediaRef(spec.featuredImageUrl(), mediaUrlsByKey));
            content.setStatus(Content.ContentStatus.PUBLISHED);
            content.applyVisibility(VisibilityWindow.parse(
                    spec.visibleFrom(), spec.visibleUntil(), Boolean.TRUE.equals(spec.visibleYearly())));
            if (content.getPublishedAt() == null) {
                content.setPublishedAt(LocalDateTime.now());
            }
            content.setArchived(false);
            content.setOrderIndex(spec.orderIndex() != null ? spec.orderIndex() : idx++);

            // Asignar estructura, plantilla y data JSON (por defecto: Contenido Básico)
            String requestedStructCode = (spec.structureCode() != null && !spec.structureCode().isBlank())
                    ? spec.structureCode().trim().toLowerCase()
                    : null;
            if (requestedStructCode != null && !structuresByCode.containsKey(requestedStructCode) && structureRepository != null) {
                structureRepository.findByInstanceIdAndCode(ctx.instanceId(), requestedStructCode)
                        .ifPresent(st -> structuresByCode.put(requestedStructCode, st));
            }
            ContentStructure resolvedStructure = requestedStructCode != null
                    ? structuresByCode.getOrDefault(requestedStructCode, defaultPair != null ? defaultPair.structure() : null)
                    : (defaultPair != null ? defaultPair.structure() : null);

            ContentTemplate fallbackTemplateForStructure = (requestedStructCode != null && builtInPairs != null && builtInPairs.containsKey(requestedStructCode))
                    ? builtInPairs.get(requestedStructCode).template()
                    : (defaultPair != null ? defaultPair.template() : null);
            String requestedTemplateCode = (spec.templateCode() != null && !spec.templateCode().isBlank())
                    ? spec.templateCode().trim().toLowerCase()
                    : null;
            if (requestedTemplateCode != null && !contentTemplatesByCode.containsKey(requestedTemplateCode) && contentTemplateRepository != null) {
                contentTemplateRepository.findByInstanceIdOrderByNameAsc(ctx.instanceId()).stream()
                        .filter(t -> requestedTemplateCode.equalsIgnoreCase(t.getCode()))
                        .findFirst()
                        .ifPresent(t -> contentTemplatesByCode.put(requestedTemplateCode, t));
            }
            ContentTemplate resolvedTemplate = (spec.templateCode() != null && !spec.templateCode().isBlank())
                    ? contentTemplatesByCode.getOrDefault(spec.templateCode().trim().toLowerCase(), fallbackTemplateForStructure)
                    : fallbackTemplateForStructure;

            if (resolvedStructure != null) {
                content.setStructureId(resolvedStructure.getId());
            }
            if (resolvedTemplate != null) {
                content.setTemplateId(resolvedTemplate.getId());
            }
            if (spec.data() != null && !spec.data().isEmpty()) {
                @SuppressWarnings("unchecked")
                Map<String, Object> resolvedData = (Map<String, Object>) resolveMediaRefsInObject(spec.data(), mediaUrlsByKey);
                content.setData(resolvedData);
            } else {
                Map<String, Object> basicData = new LinkedHashMap<>();
                basicData.put("titulo", content.getTitle());
                basicData.put("descripcion", content.getExcerpt() != null ? content.getExcerpt() : "");
                basicData.put("contenido_html", content.getBody());
                content.setData(basicData);
            }

            Content saved = contentRepository.save(content);
            bySlug.put(slug, saved);
            saveContentTranslations(ctx, saved, spec, mediaUrlsByKey);
        }
        return bySlug;
    }

    /**
     * {@code objects.json}: crea y publica los objetos que falten (con su tabla) y, después de
     * tenerlos todos, sus relaciones. Devuelve cuántos objetos se crearon.
     */
    private int ensureObjects(InitializerContext ctx, Site site) {
        List<ObjectDefinitionSpec> specs = readResource(ctx, OBJECTS_FILE, new TypeReference<List<ObjectDefinitionSpec>>() {})
                .orElse(List.of());
        if (specs.isEmpty()) {
            return 0;
        }
        ObjectProvisioningAPI objectProvisioning = this.objectProvisioning.get();
        if (objectProvisioning == null) {
            log.warn("{} presente pero Objetos Dinámicos no está disponible — se omite", OBJECTS_FILE);
            return 0;
        }
        int created = 0;
        for (ObjectDefinitionSpec spec : specs) {
            if (spec == null) continue;
            ObjectProvisioningAPI.ObjectProvisionResult result = objectProvisioning.ensureObject(
                    ctx.instanceId(), site.getId(),
                    new ObjectProvisioningAPI.ObjectSpec(spec.code(), spec.name(), spec.pluralName(), spec.description(), spec.fields(),
                            spec.siteScoped(), spec.adminView()));
            if (result.created()) {
                created++;
            } else if (!result.fieldsAdded().isEmpty()) {
                log.info("Objeto '{}' ya existía: campos agregados {}", result.code(), result.fieldsAdded());
            }
        }
        for (ObjectDefinitionSpec spec : specs) {
            if (spec == null || spec.relationships() == null) continue;
            String sourceCode = firstNonBlank(spec.code(), spec.name());
            for (ObjectRelationshipSpec rel : spec.relationships()) {
                if (rel == null) continue;
                objectProvisioning.ensureRelationship(ctx.instanceId(),
                        new ObjectProvisioningAPI.RelationshipSpec(sourceCode, rel.target(), rel.name(), rel.label(), rel.type()));
            }
        }
        return created;
    }

    /** {@code workflows.json}: crea los flujos que falten. Devuelve cuántos se crearon. */
    private int ensureWorkflows(InitializerContext ctx, Site site) {
        List<WorkflowSpecJson> specs = readResource(ctx, WORKFLOWS_FILE, new TypeReference<List<WorkflowSpecJson>>() {})
                .orElse(List.of());
        if (specs.isEmpty()) {
            return 0;
        }
        WorkflowProvisioningAPI workflowProvisioning = this.workflowProvisioning.get();
        if (workflowProvisioning == null) {
            log.warn("{} presente pero Flujos de Trabajo no está disponible — se omite", WORKFLOWS_FILE);
            return 0;
        }
        int created = 0;
        for (WorkflowSpecJson spec : specs) {
            if (spec == null) continue;
            List<WorkflowProvisioningAPI.StepSpec> steps = new ArrayList<>();
            if (spec.steps() != null) {
                for (WorkflowStepSpecJson step : spec.steps()) {
                    if (step == null) continue;
                    steps.add(new WorkflowProvisioningAPI.StepSpec(
                            step.stepKey(), step.title(), step.stepType(), step.orderIndex(),
                            jsonText(step.schemaData()), jsonText(step.transitions())));
                }
            }
            boolean isNew = workflowProvisioning.ensureWorkflow(ctx.instanceId(), site.getId(),
                    new WorkflowProvisioningAPI.WorkflowSpec(
                            spec.slug(), spec.code(), spec.name(), spec.description(), spec.category(), spec.status(),
                            jsonText(spec.settingsJson()), steps));
            if (isNew) {
                created++;
            }
        }
        return created;
    }

    private org.springframework.beans.factory.ObjectProvider<io.blocktics.platform.security.RoleProvisioningAPI> roleProvisioning;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setRoleProvisioning(org.springframework.beans.factory.ObjectProvider<io.blocktics.platform.security.RoleProvisioningAPI> roleProvisioning) {
        this.roleProvisioning = roleProvisioning;
    }

    /**
     * {@code roles.json}: crea los roles de negocio que falten y agrega permisos a los existentes (nunca quita).
     * Ver {@link io.blocktics.platform.security.RoleProvisioningAPI}.
     */
    void ensureRoles(InitializerContext ctx) {
        List<io.blocktics.platform.security.RoleProvisioningAPI.RoleSpec> specs = readResource(ctx, ROLES_FILE,
                new TypeReference<List<io.blocktics.platform.security.RoleProvisioningAPI.RoleSpec>>() {})
                .orElse(List.of());
        if (specs.isEmpty()) {
            return;
        }
        io.blocktics.platform.security.RoleProvisioningAPI api = roleProvisioning != null ? roleProvisioning.getIfAvailable() : null;
        if (api == null) {
            log.warn("{} presente pero el módulo de permisos no está disponible — se omite", ROLES_FILE);
            return;
        }
        for (io.blocktics.platform.security.RoleProvisioningAPI.RoleSpec spec : specs) {
            if (spec == null) continue;
            io.blocktics.platform.security.RoleProvisioningAPI.Result r = api.ensureRole(ctx.instanceId(), spec);
            log.info("{}: rol {} {} ({} permisos agregados{})", ROLES_FILE, spec.name(), r.created() ? "creado" : "ya existía",
                    r.permissionsAdded(), r.skipped().isEmpty() ? "" : ", omitidos " + r.skipped());
        }
    }

    /** {@code dashboards.json}: crea los tableros que falten (no toca los que ya existen). */
    private int ensureDashboards(InitializerContext ctx) {
        List<DashboardSpecJson> specs = readResource(ctx, DASHBOARDS_FILE, new TypeReference<List<DashboardSpecJson>>() {})
                .orElse(List.of());
        if (specs.isEmpty()) {
            return 0;
        }
        ObjectProvisioningAPI objectProvisioning = this.objectProvisioning.get();
        if (objectProvisioning == null) {
            log.warn("{} presente pero Objetos Dinámicos no está disponible — se omite", DASHBOARDS_FILE);
            return 0;
        }
        int created = 0;
        for (DashboardSpecJson spec : specs) {
            if (spec == null) continue;
            if (objectProvisioning.ensureDashboard(ctx.instanceId(), new ObjectProvisioningAPI.DashboardSpec(
                    spec.code(), spec.name(), spec.description(), spec.scope(),
                    spec.menu() == null || spec.menu(), spec.blocks()))) {
                created++;
            }
        }
        return created;
    }

    /** {@code object-entries.json}: inserta registros iniciales que falten. Devuelve cuántos se insertaron. */
    private int ensureObjectEntries(InitializerContext ctx, Site site) {
        List<ObjectEntriesSpec> specs = readResource(ctx, OBJECT_ENTRIES_FILE, new TypeReference<List<ObjectEntriesSpec>>() {})
                .orElse(List.of());
        if (specs.isEmpty()) {
            return 0;
        }
        ObjectProvisioningAPI objectProvisioning = this.objectProvisioning.get();
        if (objectProvisioning == null) {
            log.warn("{} presente pero Objetos Dinámicos no está disponible — se omite", OBJECT_ENTRIES_FILE);
            return 0;
        }
        int inserted = 0;
        for (ObjectEntriesSpec spec : specs) {
            if (spec == null || spec.objectCode() == null || spec.objectCode().isBlank()) continue;
            if (Boolean.TRUE.equals(spec.demoOnly()) && !ctx.loadDemoData()) continue;
            List<Map<String, Object>> entries = new ArrayList<>();
            if (spec.entries() != null) {
                entries.addAll(spec.entries());
            }
            if (spec.file() != null && !spec.file().isBlank()) {
                String file = requireRelativeDataFile(spec.file());
                List<Map<String, Object>> fromFile = readResource(ctx, file, new TypeReference<List<Map<String, Object>>>() {})
                        .orElseThrow(() -> new IllegalStateException(OBJECT_ENTRIES_FILE + ": archivo no encontrado '" + file + "'"));
                entries.addAll(fromFile);
            }
            if (spec.siteField() == null || spec.siteField().isBlank()) {
                inserted += objectProvisioning.seedEntries(ctx.instanceId(), site.getId(), spec.objectCode(), spec.keyField(), entries);
                continue;
            }
            // Cada registro va al sitio cuyo código trae en siteField (p. ej. la marca de un producto)
            if (spec.keyField() == null || spec.keyField().isBlank()) {
                // Sin keyField solo se siembra un objeto vacío: tras el primer sitio, los demás grupos se omitirían
                throw new IllegalArgumentException(OBJECT_ENTRIES_FILE + ": '" + spec.objectCode() + "' usa siteField y necesita keyField.");
            }
            String siteField = spec.siteField().trim();
            Map<String, UUID> siteIdsByCode = new HashMap<>();
            for (Site s : siteRepository.findByInstanceId(ctx.instanceId())) {
                siteIdsByCode.put(s.getCode(), s.getId());
            }
            Map<UUID, List<Map<String, Object>>> bySite = new LinkedHashMap<>();
            for (Map<String, Object> entry : entries) {
                Object code = entry != null ? entry.get(siteField) : null;
                UUID target = code != null ? siteIdsByCode.get(code.toString().trim()) : null;
                if (target == null) {
                    log.warn("{}: registro de '{}' con {}='{}' no corresponde a ningún sitio — queda en '{}'",
                            OBJECT_ENTRIES_FILE, spec.objectCode(), siteField, code, site.getCode());
                    target = site.getId();
                }
                bySite.computeIfAbsent(target, k -> new ArrayList<>()).add(entry);
            }
            for (Map.Entry<UUID, List<Map<String, Object>>> group : bySite.entrySet()) {
                inserted += objectProvisioning.seedEntries(ctx.instanceId(), group.getKey(), spec.objectCode(), spec.keyField(), group.getValue());
            }
        }
        return inserted;
    }

    private String requireRelativeDataFile(String raw) {
        String file = raw.trim().replace('\\', '/');
        if (file.startsWith("/") || file.contains("..") || file.contains(":")) {
            throw new IllegalArgumentException(OBJECT_ENTRIES_FILE + ": 'file' debe ser una ruta relativa dentro del initializer: " + raw);
        }
        return file;
    }

    /** Acepta un objeto JSON o un texto con JSON y devuelve el texto. */
    private String jsonText(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        if (node.isString()) {
            return node.asString("");
        }
        try {
            return objectMapper.writeValueAsString(node);
        } catch (JacksonException e) {
            throw new IllegalStateException("JSON inválido en initializer: " + e.getMessage(), e);
        }
    }

    private int ensurePages(InitializerContext ctx,
                            Site site,
                            UUID authorId,
                            Map<String, UUID> adtByCode,
                            Map<String, Content> contentsBySlug,
                            Map<String, String> mediaUrlsByKey) {
        List<PageSpec> specs = readResource(ctx, PAGES_FILE, new TypeReference<List<PageSpec>>() {})
                .orElse(List.of());
        UUID defaultPageTypeId = resolveDefaultPageTypeId(ctx.instanceId());
        boolean refreshExisting = Boolean.TRUE.equals(ctx.attributes().get("refreshExisting"));
        Map<String, Page> pagesBySlug = new LinkedHashMap<>();
        adtByCode = withInstanceDisplayTemplates(ctx.instanceId(), specs, adtByCode);

        int created = 0;
        int idx = 0;
        for (PageSpec spec : specs) {
            if (spec.slug() == null || spec.slug().isBlank() || spec.title() == null) {
                continue;
            }
            String slug = spec.slug().trim().toLowerCase();
            Optional<Page> existingOpt = pageRepository.findBySiteIdAndInstanceIdAndSlug(site.getId(), ctx.instanceId(), slug);
            if (existingOpt.isPresent() && !refreshExisting) {
                Page existing = existingOpt.get();
                // ADR-0057: el permiso declarado se completa en páginas ya creadas, sin pisar uno puesto a mano.
                if (existing.getAccessPermission() == null && spec.accessPermission() != null
                        && !spec.accessPermission().isBlank()) {
                    existing.setAccessPermission(spec.accessPermission());
                    existing = pageRepository.save(existing);
                    log.info("Página '{}': permiso de acceso {}", slug, existing.getAccessPermission());
                }
                // La ubicación declarada se completa si la página aún no tiene una (sin pisar la del panel).
                if (spec.navPlacement() != null && !spec.navPlacement().isBlank()
                        && (existing.getConfig() == null || !existing.getConfig().containsKey("navPlacement"))
                        && !"both".equals(Page.normalizeNavPlacement(spec.navPlacement()))) {
                    existing.setNavPlacement(spec.navPlacement());
                    existing = pageRepository.save(existing);
                    log.info("Página '{}': navPlacement {}", slug, existing.navPlacement());
                }
                pagesBySlug.put(slug, existing);
                continue;
            }

            boolean isPublic = spec.isPublic() == null || spec.isPublic();
            PageLayoutDto layout = buildPageLayout(spec, adtByCode, contentsBySlug, mediaUrlsByKey);

            Page page = existingOpt.orElseGet(Page::new);
            page.setInstanceId(ctx.instanceId());
            page.setSiteId(site.getId());
            page.setAuthorId(authorId);
            if (page.getPageTypeId() == null) {
                page.setPageTypeId(defaultPageTypeId);
            }
            if (spec.parentSlug() != null && !spec.parentSlug().isBlank()) {
                String pSlug = spec.parentSlug().trim().toLowerCase();
                Page parent = pagesBySlug.get(pSlug);
                if (parent == null) {
                    parent = pageRepository.findBySiteIdAndInstanceIdAndSlug(site.getId(), ctx.instanceId(), pSlug).orElse(null);
                }
                page.setParentPage(parent);
            } else {
                page.setParentPage(null);
            }
            page.setSlug(slug);
            page.setTitle(spec.title().trim());
            page.setDescription(spec.description());
            page.setUrl((isPublic ? "/public/" : "/private/") + site.getCode() + "/" + slug);
            page.setIsPublic(isPublic);
            if (spec.accessPermission() != null && !spec.accessPermission().isBlank()) {
                page.setAccessPermission(spec.accessPermission());
            }
            if (spec.navPlacement() != null) {
                page.setNavPlacement(spec.navPlacement());
            }
            page.setIsPublished(true);
            page.setStatus(Page.PageStatus.PUBLISHED);
            if (page.getPublishedAt() == null) {
                page.setPublishedAt(LocalDateTime.now());
            }
            page.setOrderIndex(spec.orderIndex() != null ? spec.orderIndex() : idx++);
            try {
                page.setLayoutData(objectMapper.writeValueAsString(layout));
            } catch (JacksonException e) {
                throw new IllegalStateException("Error serializando layout de página '" + slug + "': " + e.getMessage(), e);
            }

            page.setSeoData(mergeSeo(page.getSeoData(), spec.seo(), mediaUrlsByKey));

            Page saved = pageRepository.save(page);
            pagesBySlug.put(slug, saved);
            savePageTranslations(ctx, saved, spec, mediaUrlsByKey);
            created++;
        }
        return created;
    }

    /** {@code contents.json → translations}: una traducción por idioma (título, resumen, cuerpo y campos). */
    private void saveContentTranslations(InitializerContext ctx, Content content, ContentSpec spec,
                                         Map<String, String> mediaUrlsByKey) {
        if (i18nService == null || spec.translations() == null) return;
        spec.translations().forEach((locale, tr) -> {
            if (locale == null || locale.isBlank() || tr == null) return;
            @SuppressWarnings("unchecked")
            Map<String, Object> data = tr.data() != null
                    ? (Map<String, Object>) resolveMediaRefsInObject(tr.data(), mediaUrlsByKey)
                    : null;
            String title = tr.title() != null && !tr.title().isBlank() ? tr.title() : content.getTitle();
            String body = tr.body() != null ? resolveMediaRef(tr.body(), mediaUrlsByKey) : null;
            if (spec.data() == null || spec.data().isEmpty()) {
                // Contenido Básico: su plantilla lee estos campos, igual que en el idioma principal
                Map<String, Object> basic = new LinkedHashMap<>();
                basic.put("titulo", title);
                if (tr.excerpt() != null) basic.put("descripcion", tr.excerpt());
                if (body != null) basic.put("contenido_html", body);
                if (data != null) basic.putAll(data);
                data = basic;
            }
            i18nService.saveContentTranslation(ctx.instanceId(), content.getId(), locale.trim(), title,
                    tr.excerpt(), body, data);
        });
    }

    /** Los campos declarados reemplazan a los guardados; los demás, también los puestos en el panel, se conservan. */
    private String mergeSeo(String current, PageSeoSpec spec, Map<String, String> mediaUrlsByKey) {
        if (spec == null) return current;
        PageSeo saved = PageSeo.parse(current);
        Map<String, String> merged = new LinkedHashMap<>();
        putSeo(merged, "title", spec.title(), saved.title());
        putSeo(merged, "description", spec.description(), saved.description());
        putSeo(merged, "keywords", spec.keywords(), saved.keywords());
        String image = resolveMediaRef(spec.image(), mediaUrlsByKey);
        if (image != null && image.trim().startsWith(MEDIA_REF_PREFIX)) {
            log.warn("Imagen SEO '{}' no encontrada entre los medios del initializer — se omite", image);
            image = null;
        }
        putSeo(merged, "image", image, saved.image());
        return merged.isEmpty() ? null : objectMapper.writeValueAsString(merged);
    }

    private static void putSeo(Map<String, String> target, String key, String declared, String saved) {
        String value = declared != null && !declared.isBlank() ? declared.trim() : saved;
        if (!value.isBlank()) target.put(key, value);
    }

    /** {@code pages.json → translations}: título, descripción y SEO por idioma (el layout se comparte). */
    private void savePageTranslations(InitializerContext ctx, Page page, PageSpec spec, Map<String, String> mediaUrlsByKey) {
        if (i18nService == null || spec.translations() == null) return;
        spec.translations().forEach((locale, tr) -> {
            if (locale == null || locale.isBlank() || tr == null || tr.title() == null || tr.title().isBlank()) return;
            var existing = i18nService.listPageTranslations(page.getId()).stream()
                    .filter(t -> locale.trim().equalsIgnoreCase(t.getLocale()))
                    .findFirst();
            i18nService.savePageTranslation(ctx.instanceId(), page.getId(), locale.trim(), tr.title(), tr.description(),
                    existing.map(io.blocktics.apps.cms.domain.PageTranslation::getLayoutData).orElse(null),
                    mergeSeo(existing.map(io.blocktics.apps.cms.domain.PageTranslation::getSeoData).orElse(null), tr.seo(), mediaUrlsByKey));
        });
    }

    /**
     * Agrega a {@code adtByCode} las ADT que las páginas referencian y que no declara este sitio,
     * buscándolas por código en la instancia (las pudo crear otro sitio del initializer).
     */
    private Map<String, UUID> withInstanceDisplayTemplates(UUID instanceId, List<PageSpec> specs, Map<String, UUID> adtByCode) {
        Map<String, UUID> resolved = new HashMap<>(adtByCode);
        for (PageSpec spec : specs) {
            for (ZoneItemSpec item : zoneItems(spec)) {
                if (item == null || item.displayTemplateCode() == null || item.displayTemplateCode().isBlank()
                        || item.widgetCode() == null || item.widgetCode().isBlank()) {
                    continue;
                }
                String code = item.displayTemplateCode().trim().toLowerCase();
                if (resolved.containsKey(code)) {
                    continue;
                }
                displayTemplateRepository.findByInstanceIdAndWidgetCodeOrderByNameAsc(instanceId, item.widgetCode().trim().toLowerCase())
                        .stream()
                        .filter(t -> code.equals(t.getCode()))
                        .findFirst()
                        .ifPresentOrElse(t -> resolved.put(code, t.getId()),
                                () -> log.warn("displayTemplateCode '{}' no existe en la instancia — el widget '{}' usará su plantilla por defecto",
                                        code, item.widgetCode()));
            }
        }
        return resolved;
    }

    private List<ZoneItemSpec> zoneItems(PageSpec spec) {
        List<ZoneItemSpec> items = new ArrayList<>();
        if (spec.sections() != null) {
            for (SectionSpec sec : spec.sections()) {
                if (sec == null) continue;
                for (List<ZoneItemSpec> slot : sec.allSlots()) {
                    if (slot != null) items.addAll(slot);
                }
            }
        }
        if (spec.zones() != null) {
            for (List<ZoneItemSpec> zone : spec.zones().values()) {
                if (zone != null) items.addAll(zone);
            }
        }
        return items;
    }

    private PageLayoutDto buildPageLayout(PageSpec spec,
                                          Map<String, UUID> adtByCode,
                                          Map<String, Content> contentsBySlug,
                                          Map<String, String> mediaUrlsByKey) {
        PageLayoutDto layout = new PageLayoutDto();
        if (spec.containerWidth() != null && !spec.containerWidth().isBlank()) {
            layout.setContainerWidth(spec.containerWidth());
        }
        if (spec.columnSplit() != null && !spec.columnSplit().isBlank()) {
            layout.setColumnSplit(spec.columnSplit());
        }
        if (spec.mainRatio() != null) {
            layout.setMainRatio(spec.mainRatio());
            layout.setSidebarRatio(100 - spec.mainRatio());
        }

        if (spec.sections() != null && !spec.sections().isEmpty()) {
            layout.setTemplate("sections-v2");
            List<PageLayoutDto.LayoutSectionDto> sectionDtos = new ArrayList<>();
            int secIdx = 1;
            for (SectionSpec secSpec : spec.sections()) {
                if (secSpec == null) continue;
                PageLayoutDto.LayoutSectionDto sec = new PageLayoutDto.LayoutSectionDto();
                sec.setId(firstNonBlank(secSpec.id(), "sec-" + secIdx));
                sec.setName(firstNonBlank(secSpec.name(), "Sección " + secIdx));
                if (secSpec.width() != null) sec.setWidth(secSpec.width());
                if (secSpec.contentWidth() != null) sec.setContentWidth(secSpec.contentWidth());
                if (secSpec.columns() != null) sec.setColumns(secSpec.columns());
                if (secSpec.paddingY() != null) sec.setPaddingY(secSpec.paddingY());
                if (secSpec.gap() != null) sec.setGap(secSpec.gap());
                if (secSpec.cardChrome() != null) sec.setCardChrome(secSpec.cardChrome());
                sec.setVisibleFrom(secSpec.visibleFrom());
                sec.setVisibleUntil(secSpec.visibleUntil());
                sec.setVisibleYearly(secSpec.visibleYearly());
                sec.validatedWindow();

                if (secSpec.background() != null) {
                    SectionBackgroundSpec bgSpec = secSpec.background();
                    PageLayoutDto.SectionBackgroundDto bg = new PageLayoutDto.SectionBackgroundDto();
                    if (bgSpec.type() != null) bg.setType(bgSpec.type());
                    if (bgSpec.color() != null) bg.setColor(bgSpec.color());
                    if (bgSpec.gradientFrom() != null) bg.setGradientFrom(bgSpec.gradientFrom());
                    if (bgSpec.gradientVia() != null) bg.setGradientVia(bgSpec.gradientVia());
                    if (bgSpec.gradientTo() != null) bg.setGradientTo(bgSpec.gradientTo());
                    if (bgSpec.gradientDirection() != null) bg.setGradientDirection(bgSpec.gradientDirection());
                    if (bgSpec.gradientSpeed() != null) bg.setGradientSpeed(bgSpec.gradientSpeed());
                    if (bgSpec.imageUrl() != null) bg.setImageUrl(resolveMediaRef(bgSpec.imageUrl(), mediaUrlsByKey));
                    if (bgSpec.overlayColor() != null) bg.setOverlayColor(bgSpec.overlayColor());
                    if (bgSpec.overlayOpacity() != null) bg.setOverlayOpacity(bgSpec.overlayOpacity());
                    if (bgSpec.textTone() != null) bg.setTextTone(bgSpec.textTone());
                    sec.setBackground(bg);
                }

                sec.setSlots(resolveSlots(secSpec.slots(), adtByCode, contentsBySlug, mediaUrlsByKey));
                if (secSpec.rows() != null) {
                    List<List<PageLayoutDto.LayoutRowDto>> rowsByColumn = new ArrayList<>();
                    for (List<RowSpec> columnRows : secSpec.rows()) {
                        List<PageLayoutDto.LayoutRowDto> rows = new ArrayList<>();
                        for (RowSpec rowSpec : columnRows != null ? columnRows : List.<RowSpec>of()) {
                            if (rowSpec == null) continue;
                            PageLayoutDto.LayoutRowDto row = new PageLayoutDto.LayoutRowDto();
                            if (rowSpec.columns() != null) row.setColumns(rowSpec.columns());
                            row.setSlots(resolveSlots(rowSpec.slots(), adtByCode, contentsBySlug, mediaUrlsByKey));
                            row.ensureSlots();
                            rows.add(row);
                        }
                        rowsByColumn.add(rows);
                    }
                    sec.setRows(rowsByColumn);
                }
                sec.ensureSlots();
                sectionDtos.add(sec);
                secIdx++;
            }
            layout.setSections(sectionDtos);
            layout.setZones(null);
            return layout;
        }

        if (spec.zones() != null) {
            for (Map.Entry<String, List<ZoneItemSpec>> entry : spec.zones().entrySet()) {
                List<PageLayoutDto.LayoutItemDto> zoneItems = new ArrayList<>();
                if (entry.getValue() != null) {
                    for (ZoneItemSpec itemSpec : entry.getValue()) {
                        PageLayoutDto.LayoutItemDto item = toLayoutItem(itemSpec, adtByCode, contentsBySlug, mediaUrlsByKey);
                        if (item != null) {
                            zoneItems.add(item);
                        }
                    }
                }
                layout.getZones().put(entry.getKey(), zoneItems);
            }
        }
        return layout;
    }

    private List<List<PageLayoutDto.LayoutItemDto>> resolveSlots(List<List<ZoneItemSpec>> slotSpecs,
                                                                 Map<String, UUID> adtByCode,
                                                                 Map<String, Content> contentsBySlug,
                                                                 Map<String, String> mediaUrlsByKey) {
        List<List<PageLayoutDto.LayoutItemDto>> slots = new ArrayList<>();
        if (slotSpecs == null) return slots;
        for (List<ZoneItemSpec> slotSpec : slotSpecs) {
            List<PageLayoutDto.LayoutItemDto> items = new ArrayList<>();
            if (slotSpec != null) {
                for (ZoneItemSpec itemSpec : slotSpec) {
                    PageLayoutDto.LayoutItemDto item = toLayoutItem(itemSpec, adtByCode, contentsBySlug, mediaUrlsByKey);
                    if (item != null) items.add(item);
                }
            }
            slots.add(items);
        }
        return slots;
    }

    private PageLayoutDto.LayoutItemDto toLayoutItem(ZoneItemSpec itemSpec,
                                                     Map<String, UUID> adtByCode,
                                                     Map<String, Content> contentsBySlug,
                                                     Map<String, String> mediaUrlsByKey) {
        if (itemSpec == null) return null;
        String type = itemSpec.type() != null ? itemSpec.type().trim().toLowerCase() : "content";

        if ("widget".equals(type)) {
            if (itemSpec.widgetCode() == null || itemSpec.widgetCode().isBlank()) return null;
            PageLayoutDto.LayoutItemDto dto = new PageLayoutDto.LayoutItemDto();
            dto.setType("widget");
            dto.setWidgetCode(itemSpec.widgetCode().trim().toLowerCase());
            dto.setTitle(firstNonBlank(itemSpec.title(), itemSpec.widgetCode()));
            dto.setCategory(itemSpec.category());
            if (itemSpec.displayTemplateCode() != null && !itemSpec.displayTemplateCode().isBlank()) {
                dto.setDisplayTemplateId(adtByCode.get(itemSpec.displayTemplateCode().trim().toLowerCase()));
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> resolvedWidgetCfg = itemSpec.config() != null
                    ? (Map<String, Object>) resolveMediaRefsInObject(itemSpec.config(), mediaUrlsByKey)
                    : Map.of();
            dto.setConfig(resolvedWidgetCfg);
            return dto;
        }

        if (itemSpec.contentSlug() != null && !itemSpec.contentSlug().isBlank()) {
            Content content = contentsBySlug.get(itemSpec.contentSlug().trim().toLowerCase());
            if (content == null) {
                log.warn("Contenido referenciado por slug '{}' no encontrado en contents.json — omitiendo bloque",
                        itemSpec.contentSlug());
                return null;
            }
            return new PageLayoutDto.LayoutItemDto(
                    content.getId(),
                    "content",
                    firstNonBlank(itemSpec.title(), content.getTitle()),
                    firstNonBlank(itemSpec.category(), content.getCategory())
            );
        }
        return null;
    }

    private boolean resourceExists(InitializerContext ctx, String fileName) {
        Optional<Path> fsPath = ctx.resolveResource(fileName);
        if (fsPath.isPresent() && Files.isRegularFile(fsPath.get())) {
            return true;
        }
        return resolveClasspathResource(ctx, fileName).map(ClassPathResource::exists).orElse(false);
    }

    private <T> Optional<T> readResource(InitializerContext ctx, String fileName, TypeReference<T> typeRef) {
        Optional<Path> fsPath = ctx.resolveResource(fileName);
        if (fsPath.isPresent() && Files.isRegularFile(fsPath.get())) {
            try (InputStream in = Files.newInputStream(fsPath.get())) {
                return Optional.of(objectMapper.readValue(in, typeRef));
            } catch (IOException | JacksonException e) {
                throw new IllegalStateException("Error leyendo " + fsPath.get() + ": " + e.getMessage(), e);
            }
        }
        Optional<ClassPathResource> cp = resolveClasspathResource(ctx, fileName);
        if (cp.isPresent() && cp.get().exists()) {
            try (InputStream in = cp.get().getInputStream()) {
                return Optional.of(objectMapper.readValue(in, typeRef));
            } catch (IOException | JacksonException e) {
                throw new IllegalStateException("Error leyendo classpath:" + cp.get().getPath() + ": " + e.getMessage(), e);
            }
        }
        return Optional.empty();
    }

    private Optional<ClassPathResource> resolveClasspathResource(InitializerContext ctx, String fileName) {
        if (ctx.blueprintId() == null || ctx.blueprintId().isBlank()) {
            return Optional.empty();
        }
        String sanitized = ctx.blueprintId().trim().toLowerCase().replaceAll("[^a-z0-9\\-_]", "");
        if (sanitized.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new ClassPathResource("initializers/" + sanitized + "/" + fileName));
    }

    private UUID resolveDefaultPageTypeId(UUID instanceId) {
        List<PageType> types = pageTypeRepository.findAvailableForInstance(instanceId);
        if (types == null || types.isEmpty()) {
            types = pageTypeRepository.findByInstanceIdIsNullAndIsActiveTrue();
        }
        if (types == null || types.isEmpty()) {
            return null;
        }
        return types.stream()
                .filter(pt -> pt.getCode() != null && ("content".equalsIgnoreCase(pt.getCode()) || "standard".equalsIgnoreCase(pt.getCode())))
                .findFirst()
                .orElse(types.get(0))
                .getId();
    }

    private UUID resolveOrganizationId(InitializerContext ctx) {
        Object raw = ctx.attributes().get("organizationId");
        if (raw instanceof UUID uuid) return uuid;
        if (raw instanceof String s && !s.isBlank()) {
            try { return UUID.fromString(s.trim()); } catch (IllegalArgumentException ignored) {}
        }
        return siteRepository.findByInstanceId(ctx.instanceId()).stream()
                .map(Site::getOrganizationId)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(ctx.instanceId());
    }

    private UUID resolveAuthorId(InitializerContext ctx) {
        Object raw = ctx.attributes().get("ownerUserId");
        if (raw instanceof UUID uuid) return uuid;
        if (raw instanceof String s && !s.isBlank()) {
            try { return UUID.fromString(s.trim()); } catch (IllegalArgumentException ignored) {}
        }
        return ctx.instanceId();
    }

    private String truncateLocale(String locale) {
        if (locale == null || locale.isBlank()) return "es";
        return locale.length() > 10 ? locale.substring(0, 10) : locale;
    }

    private String firstNonBlank(String... candidates) {
        for (String c : candidates) {
            if (c != null && !c.isBlank()) return c.trim();
        }
        return null;
    }
}
