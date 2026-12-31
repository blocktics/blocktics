package io.blocktics.apps.cms.service;

import io.blocktics.apps.cms.domain.Content;
import io.blocktics.apps.cms.domain.ContentStructure;
import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.dto.PageSeo;
import io.blocktics.apps.cms.dto.SeoHead;
import io.blocktics.apps.cms.dto.SiteThemeConfig;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.repository.ContentStructureRepository;
import io.blocktics.apps.cms.repository.PageRepository;
import io.blocktics.apps.cms.repository.SiteRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Direcciones que ven los buscadores: canonical, idiomas, Open Graph y mapa del sitio (RULE-SEO-*). */
@Service
public class CmsSeoService {

    private static final Logger log = LoggerFactory.getLogger(CmsSeoService.class);

    /** Máximo de direcciones por archivo según sitemaps.org. */
    static final int MAX_URLS = 50_000;

    private static final List<String> HOME_SLUGS = List.of("inicio", "home", "index", "principal", "portada", "main");

    public record SitemapEntry(String url, LocalDate lastModified) {}

    private final SiteRepository siteRepository;
    private final PageRepository pageRepository;
    private final ContentRepository contentRepository;
    private final ContentStructureRepository structureRepository;
    private final String publicUrl;

    public CmsSeoService(SiteRepository siteRepository,
                         PageRepository pageRepository,
                         ContentRepository contentRepository,
                         ContentStructureRepository structureRepository,
                         @Value("${blocktics.public-url:}") String publicUrl) {
        this.siteRepository = siteRepository;
        this.pageRepository = pageRepository;
        this.contentRepository = contentRepository;
        this.structureRepository = structureRepository;
        this.publicUrl = validatedPublicUrl(publicUrl);
    }

    private static String validatedPublicUrl(String raw) {
        String url = raw == null ? "" : raw.trim().replaceAll("/+$", "");
        if (!url.isEmpty() && !url.matches("(?i)https?://[^/?#\\s]+(/[^?#\\s]*)?")) {
            throw new IllegalArgumentException(
                "blocktics.public-url (BLOCKTICS_PUBLIC_URL) debe ser una dirección como https://www.ejemplo.com");
        }
        return url;
    }

    // ── Portada y sitio principal ────────────────────────────────────────────

    /** Sitio que se muestra en {@code /}: el marcado con {@code isDefault} o, si no hay, el primero activo. */
    public static Optional<Site> defaultSite(List<Site> sites) {
        List<Site> active = sites.stream().filter(s -> s.getStatus() == Site.SiteStatus.ACTIVE).toList();
        return active.stream().filter(CmsSeoService::isDefault).findFirst().or(() -> active.stream().findFirst());
    }

    public static boolean isDefault(Site site) {
        return site.getConfig() != null && "true".equalsIgnoreCase(String.valueOf(site.getConfig().get("isDefault")));
    }

    /**
     * Portada de un sitio: {@code config.homePageSlug}, después los nombres habituales y, por último, la primera página raíz.
     *
     * @param bySlug  página visible con ese slug
     * @param visible páginas publicadas y visibles
     */
    public static Optional<Page> homePage(Site site, Function<String, Optional<Page>> bySlug, List<Page> visible) {
        Object configured = site.getConfig() != null ? site.getConfig().get("homePageSlug") : null;
        if (configured != null && !configured.toString().isBlank()) {
            Optional<Page> page = bySlug.apply(configured.toString().trim());
            if (page.isPresent()) return page;
        }
        for (String slug : HOME_SLUGS) {
            Optional<Page> page = bySlug.apply(slug);
            if (page.isPresent()) return page;
        }
        if (visible.size() == 1) return Optional.of(visible.get(0));
        return visible.stream().filter(p -> p.getParentPage() == null).min(Comparator.comparingInt(Page::getOrderIndex));
    }

    private static Optional<Page> publicHome(Site site, List<Page> publicPages) {
        return homePage(site,
            slug -> publicPages.stream().filter(p -> slug.equals(p.getSlug())).findFirst(), publicPages);
    }

    // ── Etiquetas de una página ──────────────────────────────────────────────

    /** @param sitePages páginas publicadas del sitio, ya leídas para el menú */
    public SeoHead forPage(Site site, Page page, List<Page> sitePages, PageSeo seo, String activeLocale,
                           HttpServletRequest request) {
        boolean home = publicHome(site, openToVisitors(sitePages))
            .map(p -> Objects.equals(p.getId(), page.getId())).orElse(false);
        return head(site, home ? null : page.getSlug(), "website", seo.image(), activeLocale, request);
    }

    public SeoHead forContent(Site site, Content content, String activeLocale, HttpServletRequest request) {
        return head(site, content.getSlug(), "article", content.getFeaturedImageUrl(), activeLocale, request);
    }

    /** Portada automática de un sitio que no tiene página de inicio. */
    public SeoHead forSiteIndex(Site site, HttpServletRequest request) {
        return head(site, null, "website", null, site.getLocale(), request);
    }

    private SeoHead head(Site site, String slug, String type, String image, String activeLocale, HttpServletRequest request) {
        String base = baseUrl(request);
        String url = base + path(site, slug, isRootSite(site));
        Map<String, String> alternates = new LinkedHashMap<>();
        List<String> locales = site.supportedLocaleList();
        if (locales.size() > 1) {
            for (String locale : locales) alternates.put(locale.replace('_', '-'), localized(site, url, locale));
        }
        String canonical = locales.size() > 1 ? localized(site, url, activeLocale) : url;
        String imageUrl = absoluteImage(base, image);
        if (imageUrl == null) imageUrl = absoluteImage(base, SiteThemeConfig.fromSite(site).logoUrl());
        return new SeoHead(canonical, alternates, url, type, imageUrl);
    }

    /** El idioma del sitio usa la dirección limpia; los demás, {@code ?lang=}. */
    private static String localized(Site site, String url, String locale) {
        String main = CmsI18nService.matchSupported(site.getLocale(), site.supportedLocaleList());
        boolean isMain = locale == null || locale.isBlank()
            || CmsI18nService.normalizeLocale(locale).equalsIgnoreCase(CmsI18nService.normalizeLocale(site.getLocale()))
            || locale.equalsIgnoreCase(main);
        return isMain ? url : url + "?lang=" + UriUtils.encodeQueryParam(locale, StandardCharsets.UTF_8);
    }

    private boolean isRootSite(Site site) {
        return defaultSite(siteRepository.findAll()).map(s -> Objects.equals(s.getId(), site.getId())).orElse(false);
    }

    private static String path(Site site, String slug, boolean rootSite) {
        if (slug == null && rootSite) return "/";
        String path = "/public/" + UriUtils.encodePathSegment(site.getCode(), StandardCharsets.UTF_8);
        return slug == null ? path : path + "/" + UriUtils.encodePathSegment(slug, StandardCharsets.UTF_8);
    }

    /** {@code blocktics.public-url} o, si no está definida, el dominio de la petición. */
    public String baseUrl(HttpServletRequest request) {
        return publicUrl.isEmpty() ? ServletUriComponentsBuilder.fromContextPath(request).build().toUriString() : publicUrl;
    }

    /** Las redes no muestran SVG ni imágenes incrustadas. */
    private static String absoluteImage(String base, String image) {
        if (image == null || image.isBlank()) return null;
        String url = image.trim();
        String file = url.replaceAll("[?#].*$", "").toLowerCase(Locale.ROOT);
        if (file.endsWith(".svg")) return null;
        if (file.startsWith("https://") || file.startsWith("http://")) return url;
        if (url.startsWith("//")) return "https:" + url;
        return url.startsWith("/") ? base + url : null;
    }

    // ── Mapa del sitio ───────────────────────────────────────────────────────

    /**
     * Páginas públicas y artículos publicados del sitio principal y de los demás sitios de su instancia (RULE-SEO-003).
     * Los sitios de otras instancias no aparecen: son de otro cliente.
     */
    public List<SitemapEntry> sitemap(HttpServletRequest request) {
        List<Site> sites = siteRepository.findAll();
        Site root = defaultSite(sites).orElse(null);
        if (root == null) return List.of();
        List<Site> active = sites.stream().filter(s -> s.getStatus() == Site.SiteStatus.ACTIVE).toList();
        String base = baseUrl(request);
        List<SitemapEntry> entries = new ArrayList<>();
        for (Site site : active) {
            if (!Objects.equals(site.getInstanceId(), root.getInstanceId())) continue;
            // Un código repetido entre instancias no abre en /public/{código}
            if (active.stream().filter(s -> Objects.equals(s.getCode(), site.getCode())).count() > 1) continue;
            addSite(entries, base, site, Objects.equals(site.getId(), root.getId()));
        }
        if (entries.size() > MAX_URLS) {
            log.warn("El mapa del sitio tiene {} direcciones; solo se publican las primeras {}", entries.size(), MAX_URLS);
            return List.copyOf(entries.subList(0, MAX_URLS));
        }
        return entries;
    }

    private void addSite(List<SitemapEntry> entries, String base, Site site, boolean rootSite) {
        List<Page> pages = publicPages(site);
        Set<String> pageSlugs = pageRepository.findBySiteId(site.getId()).stream()
            .map(Page::getSlug).filter(Objects::nonNull).collect(Collectors.toSet());
        // Los artículos usan la estructura básica, que se asigna sola. Las demás son de bloques (portada, tarjeta, banner).
        Set<UUID> articleStructures = structureRepository.findForSiteIncludingGlobal(site.getInstanceId(), site.getId()).stream()
            .filter(s -> ContentStructureService.DEFAULT_STRUCTURE_CODE.equals(s.getCode()))
            .map(ContentStructure::getId).collect(Collectors.toSet());
        // Si una página usa su mismo slug, esa dirección muestra la página.
        List<Content> articles = contentRepository
            .findBySiteIdAndInstanceIdAndStatusAndArchivedFalseOrderByOrderIndexAsc(
                site.getId(), site.getInstanceId(), Content.ContentStatus.PUBLISHED).stream()
            .filter(c -> c.getStructureId() == null || articleStructures.contains(c.getStructureId()))
            .filter(Content::isShownToVisitors)
            .filter(c -> c.getSlug() != null && !c.getSlug().isBlank() && !pageSlugs.contains(c.getSlug()))
            .toList();
        if (pages.isEmpty() && articles.isEmpty()) return;

        Page home = publicHome(site, pages).orElse(null);
        entries.add(new SitemapEntry(base + path(site, null, rootSite), home == null ? null : day(home.getUpdatedAt())));
        for (Page page : pages) {
            if (page == home) continue;
            entries.add(new SitemapEntry(base + path(site, page.getSlug(), rootSite), day(page.getUpdatedAt())));
        }
        for (Content content : articles) {
            entries.add(new SitemapEntry(base + path(site, content.getSlug(), rootSite), day(content.getUpdatedAt())));
        }
    }

    private List<Page> publicPages(Site site) {
        return openToVisitors(pageRepository.findBySiteIdAndInstanceIdAndIsPublishedAndIsPublic(
            site.getId(), site.getInstanceId(), true, true));
    }

    /** Lo que puede abrir un visitante sin sesión. */
    private static List<Page> openToVisitors(List<Page> pages) {
        return pages.stream()
            .filter(p -> Boolean.TRUE.equals(p.getIsPublic()) && p.getStatus() == Page.PageStatus.PUBLISHED)
            .filter(p -> p.getSlug() != null && !p.getSlug().isBlank())
            .toList();
    }

    private static LocalDate day(LocalDateTime moment) {
        return moment == null ? null : moment.toLocalDate();
    }
}
