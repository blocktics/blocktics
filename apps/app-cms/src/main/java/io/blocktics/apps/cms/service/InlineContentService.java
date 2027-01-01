package io.blocktics.apps.cms.service;

import io.blocktics.apps.cms.domain.Content;
import io.blocktics.apps.cms.domain.ContentStructure;
import io.blocktics.apps.cms.domain.ContentTranslation;
import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.dto.ContentDto;
import io.blocktics.apps.cms.dto.InlineContent;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.repository.PageRepository;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.security.AccessService;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Elegir, crear y editar contenidos desde el modo edición de una página (RULE-CONTENT-009).
 *
 * <p>Los permisos se piden en el sitio de la página, no en el sitio activo del panel. Un contenido global se ve en todos
 * los sitios, así que editarlo exige el permiso en un rol global.</p>
 */
@Service
@Transactional
public class InlineContentService {

    private static final String READ = "cms:content:read";
    private static final String WRITE = "cms:content:write";
    private static final String PUBLISH = "cms:content:publish";

    /** Límite de la columna del título en las traducciones. */
    private static final int MAX_TRANSLATED_TITLE = 255;
    private static final int MAX_TITLE = 500;

    private final ContentService contentService;
    private final ContentStructureService structureService;
    private final ContentTemplateService templateService;
    private final ContentRenderService renderService;
    private final CmsI18nService i18nService;
    private final ContentRepository contentRepository;
    private final PageRepository pageRepository;
    private final SiteRepository siteRepository;
    private final PlatformAPI platformAPI;
    private final AccessService access;

    public InlineContentService(ContentService contentService,
                                ContentStructureService structureService,
                                ContentTemplateService templateService,
                                ContentRenderService renderService,
                                CmsI18nService i18nService,
                                ContentRepository contentRepository,
                                PageRepository pageRepository,
                                SiteRepository siteRepository,
                                PlatformAPI platformAPI,
                                AccessService access) {
        this.contentService = contentService;
        this.structureService = structureService;
        this.templateService = templateService;
        this.renderService = renderService;
        this.i18nService = i18nService;
        this.contentRepository = contentRepository;
        this.pageRepository = pageRepository;
        this.siteRepository = siteRepository;
        this.platformAPI = platformAPI;
        this.access = access;
    }

    @Transactional(readOnly = true)
    public List<InlineContent.Item> list(UUID siteId) {
        requireSite(siteId, READ);
        Map<UUID, String> structures = structureService.findAll().stream()
            .collect(Collectors.toMap(ContentStructure::getId, ContentStructure::getName));
        return contentRepository.findForSiteIncludingGlobal(siteId, instanceId()).stream()
            .map(c -> new InlineContent.Item(c.getId(), c.getTitle(), c.getExcerpt(), c.getCategory(), c.getStructureId(),
                c.getStructureId() != null ? structures.getOrDefault(c.getStructureId(), "") : "",
                statusOf(c), c.getSiteId() == null, c.getUpdatedAt()))
            .toList();
    }

    /** Estructuras con las que se puede crear un contenido: activas y con alguna plantilla. */
    public List<InlineContent.Structure> structures(UUID siteId) {
        requireSite(siteId, WRITE);
        structureService.ensureDefaultStructureAndTemplate();
        return structureService.findActiveForSite(siteId).stream()
            .map(s -> structure(s, siteId))
            .filter(s -> !s.templates().isEmpty())
            .toList();
    }

    @Transactional(readOnly = true)
    public InlineContent.Card card(UUID siteId, UUID id, String locale) {
        Site site = requireSite(siteId, READ);
        return card(requireContent(site, id), site, locale);
    }

    public InlineContent.Detail detail(UUID siteId, UUID id, String locale) {
        Site site = requireSite(siteId, WRITE);
        Content content = requireContent(site, id);
        requireWritable(content);

        ContentDto dto = structureService.withStructure(ContentDto.from(content));
        ContentStructure structure = requireStructure(dto.getStructureId());
        Map<String, Object> data = new LinkedHashMap<>(dto.getData() != null ? dto.getData() : Map.of());
        String title = content.getTitle();
        String excerpt = content.getExcerpt();
        String category = content.getCategory();
        String version = String.valueOf(content.getContentVersion());

        boolean translating = isTranslation(site, locale);
        if (translating) {
            Optional<ContentTranslation> found = i18nService.findContentTranslation(id, locale, site.getLocale());
            version = translationVersion(found);
            if (found.isPresent()) {
                ContentTranslation tr = found.get();
                if (tr.getData() != null) data.putAll(tr.getData());
                title = firstText(tr.getTitle(), title);
                excerpt = firstText(tr.getSummary(), excerpt);
                category = CmsI18nService.categoryLabel(content, tr);
            }
        }
        return new InlineContent.Detail(id, title, excerpt, category, statusOf(content), content.getSiteId() == null,
            structure(structure, siteId), dto.getTemplateId(), data, translating ? locale : "", version,
            languages(site), pagesUsing(content, site),
            content.getStatus() != Content.ContentStatus.PUBLISHED && access.can(PUBLISH, content.getSiteId()));
    }

    public InlineContent.Card create(UUID siteId, InlineContent.SaveRequest request, String viewLocale) {
        Site site = requireSite(siteId, WRITE);
        if (request.publish()) requirePermission(PUBLISH, siteId);
        if (request.structureId() == null) throw new IllegalArgumentException("Elige una estructura para el contenido.");

        ContentDto dto = new ContentDto();
        dto.setSiteId(siteId);
        dto.setStructureId(request.structureId());
        applyRequest(dto, request);
        UUID id = contentService.create(dto).getId();
        if (request.publish()) contentService.publish(id);
        return card(requireContent(site, id), site, viewLocale);
    }

    /** {@code viewLocale} es el idioma en que se está viendo la página, que puede no ser el que se edita. */
    public InlineContent.Card save(UUID siteId, UUID id, InlineContent.SaveRequest request, String viewLocale) {
        Site site = requireSite(siteId, WRITE);
        Content content = requireContent(site, id);
        requireWritable(content);
        boolean publish = request.publish() && content.getStatus() != Content.ContentStatus.PUBLISHED;
        if (publish) requirePermission(PUBLISH, content.getSiteId());

        if (isTranslation(site, request.locale())) {
            saveTranslation(content, site, request);
        } else {
            requireVersion(String.valueOf(content.getContentVersion()), request.version());
            ContentDto dto = structureService.withStructure(ContentDto.from(content));
            applyRequest(dto, request);
            contentService.update(id, dto);
        }
        if (publish) contentService.publish(id);
        return card(requireContent(site, id), site, viewLocale);
    }

    private static void applyRequest(ContentDto dto, InlineContent.SaveRequest request) {
        dto.setTitle(requireTitle(request.title(), MAX_TITLE));
        dto.setExcerpt(blankToNull(request.excerpt()));
        dto.setCategory(blankToNull(request.category()));
        if (request.templateId() != null) dto.setTemplateId(request.templateId());
        dto.setData(request.data() != null ? request.data() : Map.of());
    }

    /**
     * Guarda solo los campos distintos del idioma del sitio: los demás, y los que se dejan vacíos, siguen saliendo del
     * contenido base y cambian con él (RULE-CONTENT-008).
     */
    private void saveTranslation(Content content, Site site, InlineContent.SaveRequest request) {
        if (content.getStructureId() == null) {
            throw new IllegalArgumentException("Guarda primero el contenido en el idioma del sitio; después podrás traducirlo.");
        }
        Optional<ContentTranslation> existing = i18nService.findContentTranslation(content.getId(), request.locale(), site.getLocale());
        requireVersion(translationVersion(existing), request.version());

        ContentStructure structure = requireStructure(content.getStructureId());
        Map<String, Object> base = content.getData() != null ? content.getData() : Map.of();
        Map<String, Object> merged = new LinkedHashMap<>(base);
        if (request.data() != null) {
            request.data().forEach((key, value) -> {
                if (value != null && !value.toString().isBlank()) merged.put(key, value);
            });
        }
        Map<String, Object> normalizedBase = lenient(structure, base);
        Map<String, Object> translated = new LinkedHashMap<>();
        // Lo que no es un campo de la estructura no se edita aquí, pero se conserva
        existing.map(ContentTranslation::getData).ifPresent(previous -> previous.forEach((key, value) -> {
            if (!isField(structure, key)) translated.put(key, value);
        }));
        structureService.validateAndNormalizeData(structure, merged).forEach((key, value) -> {
            if (!Objects.equals(value, normalizedBase.get(key))) translated.put(key, value);
        });

        String category = blankToNull(request.category());
        if (!isField(structure, "categoria")) {
            if (category == null || category.equals(content.getCategory())) translated.remove("categoria");
            else translated.put("categoria", category);
        }
        String excerpt = blankToNull(request.excerpt());
        i18nService.saveContentTranslation(content.getInstanceId(), content.getId(),
            existing.map(ContentTranslation::getLocale).orElse(request.locale()),
            requireTitle(request.title(), MAX_TRANSLATED_TITLE),
            Objects.equals(excerpt, content.getExcerpt()) ? null : excerpt,
            existing.map(ContentTranslation::getBody).orElse(null), translated);
    }

    /** Datos base con los mismos tipos que los validados; si no cumplen la estructura actual, tal como están. */
    private Map<String, Object> lenient(ContentStructure structure, Map<String, Object> base) {
        try {
            return structureService.validateAndNormalizeData(structure, base);
        } catch (IllegalArgumentException e) {
            return base;
        }
    }

    private static boolean isField(ContentStructure structure, String name) {
        return structure.getFields().stream().anyMatch(f -> name.equals(f.get("name")));
    }

    private InlineContent.Card card(Content content, Site site, String locale) {
        ContentTranslation tr = isTranslation(site, locale)
            ? i18nService.findContentTranslation(content.getId(), locale, site.getLocale()).orElse(null) : null;
        return new InlineContent.Card(content.getId(), content.getTitle(), content.getCategory(), statusOf(content),
            content.getSiteId() == null, content.getStructureId() != null, content.visibilityWindow().label(),
            !content.visibilityWindow().visibleToday(), renderService.renderContent(content, tr));
    }

    private InlineContent.Structure structure(ContentStructure s, UUID siteId) {
        return new InlineContent.Structure(s.getId(), s.getName(), s.getDescription(), s.getFields(),
            templateService.findActiveByStructure(s.getId(), siteId).stream()
                .map(t -> new InlineContent.Template(t.getId(), t.getName(), Boolean.TRUE.equals(t.getIsDefault())))
                .toList());
    }

    /** Páginas donde aparece: un contenido compartido cambia en todas a la vez. */
    private List<String> pagesUsing(Content content, Site site) {
        List<Page> pages = content.getSiteId() == null
            ? pageRepository.findByInstanceIdOrderByOrderIndexAscTitleAsc(site.getInstanceId())
            : pageRepository.findBySiteIdAndInstanceIdOrderByOrderIndexAscTitleAsc(site.getId(), site.getInstanceId());
        String id = content.getId().toString();
        return pages.stream()
            .filter(p -> p.getLayoutData() != null && p.getLayoutData().contains(id))
            .map(Page::getTitle)
            .toList();
    }

    private static List<InlineContent.Language> languages(Site site) {
        String main = mainLocale(site);
        List<String> others = site.supportedLocaleList().stream().filter(code -> !code.equalsIgnoreCase(main)).toList();
        if (others.isEmpty()) return List.of();
        List<InlineContent.Language> all = new ArrayList<>();
        all.add(new InlineContent.Language("", languageName(main)));
        others.forEach(code -> all.add(new InlineContent.Language(code, languageName(code))));
        return all;
    }

    private static String languageName(String code) {
        Locale locale = Locale.forLanguageTag(CmsI18nService.normalizeLocale(code));
        String name = locale.getDisplayLanguage(locale);
        return name.isBlank() ? code : name.substring(0, 1).toUpperCase(locale) + name.substring(1);
    }

    /** El idioma del sitio tal como figura en su lista: un sitio en {@code es-CO} que ofrece {@code es} tiene un solo español. */
    private static String mainLocale(Site site) {
        String listed = CmsI18nService.matchSupported(site.getLocale(), site.supportedLocaleList());
        return listed != null ? listed : CmsI18nService.normalizeLocale(site.getLocale());
    }

    private static boolean isTranslation(Site site, String locale) {
        if (locale == null || locale.isBlank()) return false;
        if (locale.equalsIgnoreCase(mainLocale(site))
            || CmsI18nService.normalizeLocale(locale).equalsIgnoreCase(CmsI18nService.normalizeLocale(site.getLocale()))) return false;
        if (site.supportedLocaleList().stream().noneMatch(locale::equalsIgnoreCase)) {
            throw new IllegalArgumentException("El sitio no tiene el idioma " + locale + ".");
        }
        return true;
    }

    private Site requireSite(UUID siteId, String permission) {
        Site site = siteRepository.findByIdAndInstanceId(siteId, instanceId())
            .orElseThrow(() -> new NoSuchElementException("Sitio no encontrado."));
        requirePermission(permission, siteId);
        return site;
    }

    private Content requireContent(Site site, UUID id) {
        return contentRepository.findByIdAndInstanceId(id, site.getInstanceId())
            .filter(c -> !Boolean.TRUE.equals(c.getArchived()))
            .filter(c -> c.getSiteId() == null || c.getSiteId().equals(site.getId()))
            .orElseThrow(() -> new NoSuchElementException("El contenido ya no existe en este sitio."));
    }

    private ContentStructure requireStructure(UUID id) {
        return structureService.findById(id)
            .orElseThrow(() -> new NoSuchElementException("La estructura del contenido ya no existe."));
    }

    private void requireWritable(Content content) {
        if (content.getSiteId() == null && !access.can(WRITE, null)) {
            throw new AccessDeniedException("Este contenido es global: se muestra en todos los sitios y solo lo edita quien tiene un rol global.");
        }
    }

    private void requirePermission(String permission, UUID siteId) {
        if (!access.can(permission, siteId)) {
            throw new AccessDeniedException(PUBLISH.equals(permission)
                ? "No tienes permiso para publicar contenido." : "No tienes permiso sobre el contenido de este sitio.");
        }
    }

    private static void requireVersion(String current, String read) {
        if (!current.equals(read)) {
            throw new OptimisticLockingFailureException("El contenido cambió mientras lo editabas.");
        }
    }

    private static String translationVersion(Optional<ContentTranslation> translation) {
        return translation.map(t -> t.getLocale() + ":" + t.getVersion()).orElse("");
    }

    private static String requireTitle(String title, int max) {
        String value = blankToNull(title);
        if (value == null) throw new IllegalArgumentException("El título es requerido.");
        if (value.length() > max) throw new IllegalArgumentException("El título no puede pasar de " + max + " caracteres.");
        return value;
    }

    private static String statusOf(Content content) {
        return content.getStatus() != null ? content.getStatus().name() : Content.ContentStatus.DRAFT.name();
    }

    private static String firstText(String value, String fallback) {
        return value != null && !value.isBlank() ? value : fallback;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private UUID instanceId() {
        return platformAPI.currentTenant().instanceId();
    }
}
