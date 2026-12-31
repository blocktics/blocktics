package io.blocktics.apps.cms.widget;

import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.dto.PageLayoutDto;
import io.blocktics.apps.cms.dto.SiteThemeConfig;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.service.CmsDisplayTemplateService;
import io.blocktics.apps.cms.service.CmsI18nService;
import io.blocktics.apps.cms.web.CmsChromeLabels;
import io.blocktics.apps.cms.widget.provider.CmsContentWidgetProvider;
import io.blocktics.apps.cms.widget.provider.ObjectWidgetProvider;
import io.blocktics.platform.api.ObjectDataAPI;
import io.blocktics.platform.widget.PageWidgetDefinition;
import io.blocktics.platform.widget.PageWidgetProvider;
import io.blocktics.platform.widget.PageWidgetRenderContext;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Year;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Renderiza instancias de widgets de página (LayoutItemDto de tipo "widget")
 * delegando la preparación de configuración y contexto al {@link PageWidgetProvider} correspondiente
 * y evaluando su plantilla de visualización (personalizada o por defecto).
 */
@Service
public class PageWidgetRenderService {

    private final PageWidgetCatalog widgetCatalog;
    private final CmsDisplayTemplateService displayTemplateService;
    private final AdtTemplateEngine templateEngine;
    private final ContentRepository contentRepository;
    private final NavigationTreeService navigationTreeService;
    private final ObjectDataAPI objectDataAPI;

    public PageWidgetRenderService(PageWidgetCatalog widgetCatalog,
                                   CmsDisplayTemplateService displayTemplateService,
                                   AdtTemplateEngine templateEngine,
                                   ContentRepository contentRepository) {
        this(widgetCatalog, displayTemplateService, templateEngine, contentRepository, new NavigationTreeService(null), (ObjectDataAPI) null);
    }

    public PageWidgetRenderService(PageWidgetCatalog widgetCatalog,
                                   CmsDisplayTemplateService displayTemplateService,
                                   AdtTemplateEngine templateEngine,
                                   ContentRepository contentRepository,
                                   NavigationTreeService navigationTreeService) {
        this(widgetCatalog, displayTemplateService, templateEngine, contentRepository, navigationTreeService, (ObjectDataAPI) null);
    }

    @Autowired
    public PageWidgetRenderService(PageWidgetCatalog widgetCatalog,
                                   CmsDisplayTemplateService displayTemplateService,
                                   AdtTemplateEngine templateEngine,
                                   ContentRepository contentRepository,
                                   NavigationTreeService navigationTreeService,
                                   ObjectProvider<ObjectDataAPI> objectDataAPIProvider) {
        this(widgetCatalog, displayTemplateService, templateEngine, contentRepository, navigationTreeService,
             objectDataAPIProvider != null ? objectDataAPIProvider.getIfAvailable() : null);
    }

    public PageWidgetRenderService(PageWidgetCatalog widgetCatalog,
                                   CmsDisplayTemplateService displayTemplateService,
                                   AdtTemplateEngine templateEngine,
                                   ContentRepository contentRepository,
                                   NavigationTreeService navigationTreeService,
                                   ObjectDataAPI objectDataAPI) {
        this.widgetCatalog = widgetCatalog;
        this.displayTemplateService = displayTemplateService;
        this.templateEngine = templateEngine;
        this.contentRepository = contentRepository;
        this.navigationTreeService = navigationTreeService != null ? navigationTreeService : new NavigationTreeService(null);
        this.objectDataAPI = objectDataAPI;
    }

    private io.blocktics.platform.security.AccessService access;

    @Autowired(required = false)
    void setAccess(io.blocktics.platform.security.AccessService access) {
        this.access = access;
    }

    private CmsI18nService i18n;

    @Autowired(required = false)
    void setI18n(CmsI18nService i18n) {
        this.i18n = i18n;
    }

    /** Lo que se muestra en lugar de un widget de datos cuando falta el permiso (ADR-0057 §7). */
    static final String NO_ACCESS_HTML =
        "<div class=\"rounded-lg border border-gray-200 bg-gray-50 px-4 py-6 text-center text-sm text-gray-500\">"
        + "No tienes acceso a esta información.</div>";

    /**
     * Acceso de un widget de objetos en una página privada: {@code null} si no puede verlo; si puede, el sitio
     * por el que filtrar ({@link #ALL_SITES} = todos). En páginas públicas no se pide nada: lo que la página
     * publica es público por decisión de quien la editó.
     */
    static final UUID ALL_SITES = new UUID(0L, 0L);

    UUID objectWidgetSite(String objectCode, boolean allSites, UUID pageSiteId) {
        if (access == null || !io.blocktics.platform.security.PermissionNames.isValidSegment(objectCode)) return null;
        String read = io.blocktics.platform.security.PermissionNames.object(objectCode, "read");
        if (allSites) {
            if (access.can(read, null)) return ALL_SITES;
            // Solo tiene el permiso en algunos sitios: se le muestra el primero de ellos.
            return access.sitesWhere(read).stream().sorted().findFirst().orElse(null);
        }
        return access.can(read, pageSiteId) ? pageSiteId : null;
    }

    public String renderWidget(PageLayoutDto.LayoutItemDto item,
                               Site site,
                               Page currentPage,
                               List<Page> sitePages,
                               String pageBasePath,
                               boolean isAuthenticated) {
        return renderWidget(item, site, currentPage, sitePages, pageBasePath, isAuthenticated, null);
    }

    /**
     * Igual que {@link #renderWidget(PageLayoutDto.LayoutItemDto, Site, Page, List, String, boolean)}, en el idioma
     * {@code activeLocale}: la configuración {@code i18n.<locale>} del widget se aplica sobre la base y la plantilla
     * recibe {@code locale} (activo) y {@code lang} (idioma base, p. ej. para {@code toLocaleString}).
     */
    public String renderWidget(PageLayoutDto.LayoutItemDto item,
                               Site site,
                               Page currentPage,
                               List<Page> sitePages,
                               String pageBasePath,
                               boolean isAuthenticated,
                               String activeLocale) {
        if (item == null || !item.isWidget()) {
            return "";
        }

        String widgetCode = item.getWidgetCode().trim().toLowerCase(Locale.ROOT);
        Optional<PageWidgetDefinition> defOpt = widgetCatalog.findByCode(widgetCode);
        if (defOpt.isEmpty()) {
            return "";
        }
        PageWidgetDefinition def = defOpt.get();
        PageWidgetProvider provider = widgetCatalog.findProviderByCode(widgetCode).orElse(null);

        String templateBody = displayTemplateService
                .resolveTemplateBody(site.getInstanceId(), site.getId(), widgetCode, item.getDisplayTemplateId())
                .orElse(def.defaultTemplate());

        Map<String, Object> mergedConfig = mergeConfig(def.defaultConfig(), item.getConfig());
        applyLocalizedConfig(mergedConfig, activeLocale);
        if (provider != null) {
            provider.enrichConfig(widgetCode, mergedConfig);
        }

        // ADR-0057 §7: en una página privada, los widgets de objetos exigen su propio permiso.
        boolean privatePage = currentPage != null && Boolean.FALSE.equals(currentPage.getIsPublic());
        boolean objectWidget = "object-list".equals(widgetCode) || "object-detail".equals(widgetCode);
        UUID dataSiteId = site.getId();
        String guardedObject = null;
        // Lo calcula siempre el servidor: nunca se acepta desde la configuración guardada de la página.
        mergedConfig.remove(ObjectWidgetProvider.CROSS_SITE_UPDATE);
        // Sin AccessService (módulo de permisos ausente, p. ej. en pruebas unitarias) se renderiza como antes.
        if (privatePage && objectWidget && access != null) {
            guardedObject = String.valueOf(mergedConfig.getOrDefault("objectCode", "")).trim();
            boolean allSites = Boolean.TRUE.equals(mergedConfig.get("allSites"))
                || "true".equalsIgnoreCase(String.valueOf(mergedConfig.get("allSites")));
            UUID allowed = objectWidgetSite(guardedObject, allSites, site.getId());
            if (allowed == null) {
                return NO_ACCESS_HTML;
            }
            if (allSites && !ALL_SITES.equals(allowed)) {
                mergedConfig.put("allSites", false);
                dataSiteId = allowed;
            }
            // ADR-0057 §15: con siteItemField también se leen registros de otros sitios que nombran a este en una
            // lista. Basta el permiso de lectura en el sitio de la página. Editarlos pide el permiso en su sitio,
            // así que la acción por registro solo queda en esos registros para quien tiene el permiso global.
            if (!site.getId().equals(dataSiteId)) {
                mergedConfig.remove("siteItemField");
            }
            if (!String.valueOf(mergedConfig.getOrDefault("siteItemField", "")).isBlank()) {
                mergedConfig.put(ObjectWidgetProvider.CROSS_SITE_UPDATE,
                    access.can(io.blocktics.platform.security.PermissionNames.object(guardedObject, "update"), null));
            }
            // Botones de crear y de acción por registro solo para quien puede crear o editar. Se quitan del
            // config antes de armar los registros, para que no quede ni el botón ni el enlace al flujo.
            UUID where = Boolean.TRUE.equals(mergedConfig.get("allSites")) ? null : dataSiteId;
            if (!access.can(io.blocktics.platform.security.PermissionNames.object(guardedObject, "create"), where)) {
                mergedConfig.put("createWorkflowSlug", "");
            }
            if (!access.can(io.blocktics.platform.security.PermissionNames.object(guardedObject, "update"), where)) {
                mergedConfig.put("rowActionWorkflowSlug", "");
            }
        }

        Map<String, Object> context = buildBaseContext(mergedConfig, site, currentPage, sitePages, pageBasePath, isAuthenticated);
        String locale = activeLocale != null && !activeLocale.isBlank() ? activeLocale
                : (site.getLocale() != null && !site.getLocale().isBlank() ? site.getLocale() : "es-CO");
        context.put("locale", locale);
        context.put("lang", Locale.forLanguageTag(locale.replace('_', '-')).getLanguage());
        context.put("labels", CmsChromeLabels.forLocale(locale));
        localizePages(context, site, currentPage, sitePages, locale);
        PageWidgetRenderContext renderContext = new PageWidgetRenderContext(
                site.getInstanceId(),
                dataSiteId,
                site.getCode(),
                site.getName(),
                site.getDescription(),
                currentPage != null ? currentPage.getId() : null,
                currentPage != null ? currentPage.getSlug() : "",
                currentPage != null ? currentPage.getTitle() : "",
                currentPage != null ? currentPage.getDescription() : "",
                pageBasePath != null ? pageBasePath : "",
                isAuthenticated,
                mergedConfig,
                resolveQueryParams()
        );

        if (provider instanceof ObjectWidgetProvider objectProvider && objectDataAPI != null) {
            objectProvider.enrichContextWithApi(widgetCode, renderContext, context, objectDataAPI);
        } else if (provider instanceof CmsContentWidgetProvider && contentRepository != null) {
            // Permite usar el ContentRepository inyectado incluso en tests unitarios con new PageWidgetCatalog()
            new CmsContentWidgetProvider(contentRepository).enrichContext(widgetCode, renderContext, context);
        } else if (provider != null) {
            provider.enrichContext(widgetCode, renderContext, context);
        }

        if (provider instanceof CmsContentWidgetProvider) localizeContents(context, site, locale);
        return templateEngine.render(templateBody, context);
    }

    /** Título y descripción de la página y del menú, y descripción del sitio, en {@code locale}. */
    @SuppressWarnings("unchecked")
    private void localizePages(Map<String, Object> context, Site site, Page currentPage, List<Page> sitePages, String locale) {
        String siteDescription = SiteThemeConfig.siteDescription(site, locale);
        ((Map<String, Object>) context.get("site")).put("description", siteDescription != null ? siteDescription : "");
        if (i18n == null) return;
        if (currentPage != null) {
            i18n.findPageTranslation(currentPage.getId(), locale, site.getLocale()).ifPresent(tr -> {
                Map<String, Object> page = (Map<String, Object>) context.get("page");
                if (tr.getTitle() != null && !tr.getTitle().isBlank()) page.put("title", tr.getTitle());
                if (tr.getDescription() != null && !tr.getDescription().isBlank()) page.put("description", tr.getDescription());
            });
        }
        NavigationTreeService.localizeTitles((List<Map<String, Object>>) context.get("pages"),
                i18n.pageTitlesBySlug(sitePages, locale, site.getLocale()));
    }

    /** Título, resumen y categoría de cada contenido listado, en {@code locale}. */
    @SuppressWarnings("unchecked")
    private void localizeContents(Map<String, Object> context, Site site, String locale) {
        if (i18n == null || !(context.get("contents") instanceof List<?> items)) return;
        for (Object raw : items) {
            Map<String, Object> item = (Map<String, Object>) raw;
            String id = String.valueOf(item.getOrDefault("id", ""));
            if (id.isBlank()) continue;
            i18n.findContentTranslation(UUID.fromString(id), locale, site.getLocale()).ifPresent(tr -> {
                if (tr.getTitle() != null && !tr.getTitle().isBlank()) item.put("title", tr.getTitle());
                if (tr.getSummary() != null && !tr.getSummary().isBlank()) item.put("excerpt", tr.getSummary());
                Object category = tr.getData() != null ? tr.getData().get("categoria") : null;
                if (category == null || category.toString().isBlank()) return;
                item.put("category", category.toString());
                // Con filtro, todos los contenidos son de la misma categoría
                if (!String.valueOf(context.getOrDefault("categoryLabel", "")).isBlank()) context.put("categoryLabel", category.toString());
            });
        }
    }

    /**
     * Aplica {@code config.i18n.<locale>} (locale exacto o, si no hay, idioma base) sobre la configuración y
     * quita {@code i18n}. Los valores que son mapas (p. ej. {@code labels}) se combinan clave a clave.
     */
    @SuppressWarnings("unchecked")
    static void applyLocalizedConfig(Map<String, Object> config, String locale) {
        if (config == null) return;
        Object raw = config.remove("i18n");
        if (!(raw instanceof Map<?, ?> byLocale) || locale == null || locale.isBlank()) return;
        String exact = locale.trim().replace('_', '-');
        String lang = Locale.forLanguageTag(exact).getLanguage();
        Object picked = null;
        for (Map.Entry<?, ?> e : byLocale.entrySet()) {
            if (e.getKey() != null && exact.equalsIgnoreCase(e.getKey().toString().replace('_', '-'))) picked = e.getValue();
        }
        if (picked == null) {
            for (Map.Entry<?, ?> e : byLocale.entrySet()) {
                if (e.getKey() != null && lang.equalsIgnoreCase(e.getKey().toString())) picked = e.getValue();
            }
        }
        if (!(picked instanceof Map<?, ?> overrides)) return;
        for (Map.Entry<?, ?> e : overrides.entrySet()) {
            if (e.getKey() == null || e.getValue() == null) continue;
            String key = e.getKey().toString();
            if (e.getValue() instanceof Map<?, ?> nested && config.get(key) instanceof Map<?, ?> base) {
                Map<String, Object> combined = new LinkedHashMap<>((Map<String, Object>) base);
                nested.forEach((k, v) -> { if (k != null && v != null) combined.put(k.toString(), v); });
                config.put(key, combined);
            } else {
                config.put(key, e.getValue());
            }
        }
    }

    private Map<String, Object> mergeConfig(Map<String, Object> defaults, Map<String, Object> overrides) {
        Map<String, Object> merged = new LinkedHashMap<>();
        if (defaults != null) {
            merged.putAll(defaults);
        }
        if (overrides != null) {
            for (Map.Entry<String, Object> entry : overrides.entrySet()) {
                if (entry.getValue() != null) {
                    merged.put(entry.getKey(), entry.getValue());
                }
            }
        }
        return merged;
    }

    private Map<String, Object> buildBaseContext(Map<String, Object> config,
                                                 Site site,
                                                 Page currentPage,
                                                 List<Page> sitePages,
                                                 String pageBasePath,
                                                 boolean isAuthenticated) {
        Map<String, Object> ctx = new HashMap<>();

        String siteName = site.getName() != null ? site.getName() : "Sitio";
        String initial = siteName.isBlank() ? "B" : siteName.substring(0, 1).toUpperCase(Locale.ROOT);

        Map<String, Object> siteMap = new HashMap<>();
        siteMap.put("name", siteName);
        siteMap.put("code", site.getCode() != null ? site.getCode() : "");
        siteMap.put("description", site.getDescription() != null ? site.getDescription() : "");
        siteMap.put("locale", site.getLocale() != null && !site.getLocale().isBlank() ? site.getLocale() : "es-CO");
        siteMap.put("initial", initial);
        ctx.put("site", siteMap);

        Map<String, Object> pageMap = new HashMap<>();
        pageMap.put("title", currentPage != null && currentPage.getTitle() != null ? currentPage.getTitle() : "");
        pageMap.put("slug", currentPage != null && currentPage.getSlug() != null ? currentPage.getSlug() : "");
        pageMap.put("description", currentPage != null && currentPage.getDescription() != null ? currentPage.getDescription() : "");
        ctx.put("page", pageMap);

        ctx.put("pageBasePath", pageBasePath != null ? pageBasePath : "");
        ctx.put("isAuthenticated", isAuthenticated);
        ctx.put("currentYear", Year.now().getValue());
        ctx.put("config", config);

        List<Map<String, Object>> navNodes = navigationTreeService.buildNavNodes(
                site, currentPage, sitePages, pageBasePath, config
        );
        ctx.put("pages", navNodes);
        ctx.put("hasPages", !navNodes.isEmpty());

        return ctx;
    }

    private Map<String, String> resolveQueryParams() {
        Map<String, String> params = new HashMap<>();
        try {
            var attrs = RequestContextHolder.getRequestAttributes();
            if (attrs instanceof ServletRequestAttributes servletAttrs) {
                Map<String, String[]> raw = servletAttrs.getRequest().getParameterMap();
                if (raw != null) {
                    for (Map.Entry<String, String[]> e : raw.entrySet()) {
                        if (e.getValue() != null && e.getValue().length > 0 && e.getValue()[0] != null) {
                            params.put(e.getKey(), e.getValue()[0].trim());
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return params;
    }
}
