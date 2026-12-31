package io.blocktics.apps.cms.service;

import io.blocktics.apps.cms.domain.Content;
import io.blocktics.apps.cms.domain.ContentTranslation;
import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.PageTranslation;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.repository.ContentTranslationRepository;
import io.blocktics.apps.cms.repository.PageRepository;
import io.blocktics.apps.cms.repository.PageTranslationRepository;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Servicio oficial de multilenguaje (i18n) para {@code app-cms}:
 * <ul>
 *   <li>Resolución de idioma en cascada: parámetro explícito ({@code ?lang=} / prefijo URL)
 *       &rarr; cookie {@code bt_locale} &rarr; header {@code Accept-Language} &rarr; {@code site.locale}.</li>
 *   <li>Fallback de traducciones de páginas y contenidos: locale exacto &rarr; idioma base ({@code es-CO &rarr; es}) &rarr; entidad base.</li>
 * </ul>
 */
@Service
public class CmsI18nService {

    public static final String LOCALE_COOKIE = "bt_locale";

    private final PageRepository pageRepository;
    private final ContentRepository contentRepository;
    private final PageTranslationRepository pageTranslationRepository;
    private final ContentTranslationRepository contentTranslationRepository;

    public CmsI18nService(
            PageRepository pageRepository,
            ContentRepository contentRepository,
            PageTranslationRepository pageTranslationRepository,
            ContentTranslationRepository contentTranslationRepository
    ) {
        this.pageRepository = pageRepository;
        this.contentRepository = contentRepository;
        this.pageTranslationRepository = pageTranslationRepository;
        this.contentTranslationRepository = contentTranslationRepository;
    }

    public String resolveLocale(Site site, String requestedLang, HttpServletRequest request) {
        String defaultLocale = normalizeLocale(site != null ? site.getLocale() : "es");
        List<String> supported = site != null ? site.supportedLocaleList() : List.of(defaultLocale);

        String matched = matchSupported(requestedLang, supported);
        if (matched != null) return matched;

        if (request != null && request.getCookies() != null) {
            for (Cookie c : request.getCookies()) {
                if (LOCALE_COOKIE.equals(c.getName())) {
                    matched = matchSupported(c.getValue(), supported);
                    if (matched != null) return matched;
                }
            }
        }

        if (request != null) {
            String accept = request.getHeader("Accept-Language");
            if (accept != null && !accept.isBlank()) {
                for (String part : accept.split(",")) {
                    String candidate = part.split(";")[0].trim();
                    matched = matchSupported(candidate, supported);
                    if (matched != null) return matched;
                }
            }
        }
        return defaultLocale;
    }

    public Map<String, String> buildAlternateUrls(Site site, String currentPath) {
        Map<String, String> alternates = new LinkedHashMap<>();
        if (site == null) return alternates;
        List<String> supported = site.supportedLocaleList();
        if (supported.size() <= 1) return alternates;
        String base = (currentPath == null || currentPath.isBlank()) ? "/" : currentPath;
        String sep = base.contains("?") ? "&" : "?";
        for (String loc : supported) {
            alternates.put(loc, base + sep + "lang=" + loc);
        }
        return alternates;
    }

    @Transactional(readOnly = true)
    public Optional<PageTranslation> findPageTranslation(UUID pageId, String activeLocale, String defaultLocale) {
        if (pageId == null || activeLocale == null || activeLocale.isBlank()) {
            return Optional.empty();
        }
        if (defaultLocale != null && normalizeLocale(activeLocale).equalsIgnoreCase(normalizeLocale(defaultLocale))) {
            return Optional.empty();
        }
        Optional<PageTranslation> exact = pageTranslationRepository.findByPageIdAndLocaleIgnoreCase(pageId, activeLocale);
        if (exact.isPresent()) return exact;
        String base = baseLanguage(activeLocale);
        if (!base.equalsIgnoreCase(activeLocale)) {
            return pageTranslationRepository.findByPageIdAndLocaleIgnoreCase(pageId, base);
        }
        return Optional.empty();
    }

    @Transactional(readOnly = true)
    public Optional<ContentTranslation> findContentTranslation(UUID contentId, String activeLocale, String defaultLocale) {
        if (contentId == null || activeLocale == null || activeLocale.isBlank()) {
            return Optional.empty();
        }
        if (defaultLocale != null && normalizeLocale(activeLocale).equalsIgnoreCase(normalizeLocale(defaultLocale))) {
            return Optional.empty();
        }
        Optional<ContentTranslation> exact = contentTranslationRepository.findByContentIdAndLocaleIgnoreCase(contentId, activeLocale);
        if (exact.isPresent()) return exact;
        String base = baseLanguage(activeLocale);
        if (!base.equalsIgnoreCase(activeLocale)) {
            return contentTranslationRepository.findByContentIdAndLocaleIgnoreCase(contentId, base);
        }
        return Optional.empty();
    }

    @Transactional(readOnly = true)
    public List<PageTranslation> listPageTranslations(UUID pageId) {
        return pageTranslationRepository.findByPageIdOrderByLocaleAsc(pageId);
    }

    @Transactional
    public PageTranslation savePageTranslation(
            UUID instanceId, UUID pageId, String locale, String title, String description, String layoutData, String seoData
    ) {
        Page page = pageRepository.findById(pageId)
                .orElseThrow(() -> new IllegalArgumentException("Página no encontrada"));
        String normLocale = normalizeLocale(locale);
        PageTranslation tr = pageTranslationRepository.findByPageIdAndLocaleIgnoreCase(pageId, normLocale)
                .orElseGet(() -> {
                    PageTranslation created = new PageTranslation();
                    created.setInstanceId(instanceId);
                    created.setPage(page);
                    created.setLocale(normLocale);
                    return created;
                });
        tr.setTitle(title.trim());
        tr.setDescription(description);
        tr.setLayoutData(layoutData);
        tr.setSeoData(seoData);
        return pageTranslationRepository.save(tr);
    }

    @Transactional(readOnly = true)
    public List<ContentTranslation> listContentTranslations(UUID contentId) {
        return contentTranslationRepository.findByContentIdOrderByLocaleAsc(contentId);
    }

    @Transactional
    public ContentTranslation saveContentTranslation(
            UUID instanceId, UUID contentId, String locale, String title, String summary, String body
    ) {
        return saveContentTranslation(instanceId, contentId, locale, title, summary, body, null);
    }

    /**
     * Guarda la traducción de un contenido. {@code data} son los campos de la estructura traducidos
     * (contenido estructurado); {@code null} conserva los del idioma base al renderizar.
     */
    @Transactional
    public ContentTranslation saveContentTranslation(
            UUID instanceId, UUID contentId, String locale, String title, String summary, String body,
            Map<String, Object> data
    ) {
        Content content = contentRepository.findById(contentId)
                .orElseThrow(() -> new IllegalArgumentException("Contenido no encontrado"));
        String normLocale = normalizeLocale(locale);
        ContentTranslation tr = contentTranslationRepository.findByContentIdAndLocaleIgnoreCase(contentId, normLocale)
                .orElseGet(() -> {
                    ContentTranslation created = new ContentTranslation();
                    created.setInstanceId(instanceId);
                    created.setContent(content);
                    created.setLocale(normLocale);
                    return created;
                });
        tr.setTitle(title.trim());
        tr.setSummary(summary);
        tr.setBody(body);
        tr.setData(data != null && !data.isEmpty() ? data : null);
        return contentTranslationRepository.save(tr);
    }

    /**
     * Títulos de las páginas en el idioma activo, por slug (para cabecera, pie y menús). Solo incluye
     * las páginas con traducción (locale exacto o idioma base); el resto usa su título original.
     */
    @Transactional(readOnly = true)
    public Map<String, String> pageTitlesBySlug(Collection<Page> pages, String activeLocale, String defaultLocale) {
        Map<String, String> titles = new HashMap<>();
        if (pages == null || pages.isEmpty() || activeLocale == null || activeLocale.isBlank()) {
            return titles;
        }
        if (defaultLocale != null && normalizeLocale(activeLocale).equalsIgnoreCase(normalizeLocale(defaultLocale))) {
            return titles;
        }
        Map<UUID, Page> byId = new HashMap<>();
        for (Page p : pages) {
            if (p != null && p.getId() != null) byId.put(p.getId(), p);
        }
        if (byId.isEmpty()) return titles;
        String exact = normalizeLocale(activeLocale);
        String base = baseLanguage(activeLocale);
        Map<UUID, String> baseMatches = new HashMap<>();
        for (PageTranslation tr : pageTranslationRepository.findByPageIdIn(byId.keySet())) {
            if (tr.getTitle() == null || tr.getTitle().isBlank() || tr.getPage() == null) continue;
            Page p = byId.get(tr.getPage().getId());
            if (p == null || p.getSlug() == null) continue;
            if (exact.equalsIgnoreCase(tr.getLocale())) {
                titles.put(p.getSlug(), tr.getTitle());
            } else if (base.equalsIgnoreCase(tr.getLocale())) {
                baseMatches.put(p.getId(), tr.getTitle());
            }
        }
        baseMatches.forEach((id, title) -> titles.putIfAbsent(byId.get(id).getSlug(), title));
        return titles;
    }

    /**
     * Categoría que ve el visitante. La categoría del contenido es también el filtro de los listados y no cambia con
     * el idioma: su nombre traducido es el campo {@code categoria} de la traducción.
     */
    public static String categoryLabel(Content content, ContentTranslation translation) {
        Object label = translation != null && translation.getData() != null ? translation.getData().get("categoria") : null;
        return label != null && !label.toString().isBlank() ? label.toString() : content.getCategory();
    }

    static String matchSupported(String candidate, List<String> supported) {
        if (candidate == null || candidate.isBlank() || supported == null || supported.isEmpty()) {
            return null;
        }
        String norm = normalizeLocale(candidate);
        for (String s : supported) {
            if (normalizeLocale(s).equalsIgnoreCase(norm)) return s;
        }
        String base = baseLanguage(norm);
        for (String s : supported) {
            if (baseLanguage(normalizeLocale(s)).equalsIgnoreCase(base)) return s;
        }
        return null;
    }

    static String normalizeLocale(String raw) {
        if (raw == null || raw.isBlank()) return "es";
        return raw.trim().replace('_', '-');
    }

    static String baseLanguage(String locale) {
        if (locale == null || locale.isBlank()) return "es";
        int idx = locale.indexOf('-');
        return (idx > 0 ? locale.substring(0, idx) : locale).toLowerCase(Locale.ROOT);
    }
}
