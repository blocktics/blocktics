package io.blocktics.apps.cms.service;

import io.blocktics.apps.cms.domain.Content;
import io.blocktics.apps.cms.domain.ContentStructure;
import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.domain.VisibilityWindow;
import io.blocktics.apps.cms.dto.PageSeo;
import io.blocktics.apps.cms.dto.SeoHead;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.repository.ContentStructureRepository;
import io.blocktics.apps.cms.repository.PageRepository;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.apps.cms.web.CmsSeoController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** RULE-SEO-001 a RULE-SEO-004. */
class CmsSeoServiceTest {

    private final SiteRepository sites = mock(SiteRepository.class);
    private final PageRepository pages = mock(PageRepository.class);
    private final ContentRepository contents = mock(ContentRepository.class);
    private final ContentStructureRepository structures = mock(ContentStructureRepository.class);
    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final UUID instance = UUID.randomUUID();
    private final Site main = site("principal", instance, Map.of("isDefault", true));
    private final Site other = site("otro", instance, Map.of());

    private CmsSeoService service;

    @BeforeEach
    void setUp() {
        request.setScheme("https");
        request.setServerName("ejemplo.com");
        request.setServerPort(443);
        when(sites.findAll()).thenReturn(List.of(other, main));
        service = service("");
    }

    @Test
    void everyRouteToAPageDeclaresTheSameAddress() {
        Page home = page("inicio");
        Page about = page("quiénes somos");
        List<Page> all = List.of(home, about);

        assertThat(service.forPage(main, home, all, PageSeo.parse(null), "es", request).canonicalUrl())
            .isEqualTo("https://ejemplo.com/");
        assertThat(service.forPage(other, home, all, PageSeo.parse(null), "es", request).canonicalUrl())
            .isEqualTo("https://ejemplo.com/public/otro");
        assertThat(service.forPage(main, about, all, PageSeo.parse(null), "es", request).canonicalUrl())
            .isEqualTo("https://ejemplo.com/public/principal/qui%C3%A9nes%20somos");
    }

    @Test
    void configuredAddressWinsOverTheRequestAndMustBeValid() {
        assertThat(service("https://www.ejemplo.com/").forSiteIndex(main, request).canonicalUrl())
            .isEqualTo("https://www.ejemplo.com/");
        for (String invalid : List.of("www.ejemplo.com", "ftp://ejemplo.com", "https://", "https://ejemplo.com?a=b")) {
            assertThatIllegalArgumentException().as(invalid).isThrownBy(() -> service(invalid));
        }
    }

    @Test
    void siteLanguageUsesTheCleanAddress() {
        main.setLocale("es-CO");
        main.setSupportedLocales("es-CO,en");
        Page about = page("nosotros");

        SeoHead english = service.forPage(main, about, List.of(about, page("inicio")), PageSeo.parse(null), "en", request);
        String url = "https://ejemplo.com/public/principal/nosotros";
        assertThat(english.canonicalUrl()).isEqualTo(url + "?lang=en");
        assertThat(english.alternates()).containsExactly(Map.entry("es-CO", url), Map.entry("en", url + "?lang=en"));
        assertThat(english.defaultUrl()).isEqualTo(url);

        main.setSupportedLocales("es,en");
        assertThat(service.forSiteIndex(main, request).alternates()).containsEntry("es", "https://ejemplo.com/");
    }

    @Test
    void sharedImageIsAbsoluteAndNeverSvg() {
        assertThat(image("/cms/media/a.png")).isEqualTo("https://ejemplo.com/cms/media/a.png");
        assertThat(image("https://cdn.ejemplo.com/a.jpg?w=1")).isEqualTo("https://cdn.ejemplo.com/a.jpg?w=1");
        assertThat(image("/cms/media/logo.SVG?v=2")).isNull();
        assertThat(image("data:image/png;base64,AAAA")).isNull();

        main.setConfig(Map.of("isDefault", true, "theme", Map.of("logoUrl", "/cms/media/logo.png")));
        assertThat(image("")).as("sin imagen propia usa el logo").isEqualTo("https://ejemplo.com/cms/media/logo.png");
    }

    @Test
    void sitemapListsOnlyWhatVisitorsCanSearchFor() {
        Page home = page("inicio");
        ReflectionTestUtils.setField(home, "updatedAt", LocalDateTime.of(2026, 12, 1, 10, 0));
        Page archived = page("retirada");
        archived.setStatus(Page.PageStatus.ARCHIVED);
        Page hidden = page("reservada");
        hidden.setIsPublic(false);
        publish(main, List.of(home, page("nosotros"), archived), List.of(home, hidden));

        ContentStructure basic = structure(ContentStructureService.DEFAULT_STRUCTURE_CODE);
        ContentStructure hero = structure("hero-banner");
        when(structures.findForSiteIncludingGlobal(instance, main.getId())).thenReturn(List.of(basic, hero));
        Content article = content("casos");
        article.setStructureId(basic.getId());
        Content block = content("portada-bloque");
        block.setStructureId(hero.getId());
        Content ended = content("terminada");
        ended.applyVisibility(new VisibilityWindow(null, VisibilityWindow.today().minusDays(1), false));
        when(contents.findBySiteIdAndInstanceIdAndStatusAndArchivedFalseOrderByOrderIndexAsc(
            main.getId(), instance, Content.ContentStatus.PUBLISHED))
            .thenReturn(List.of(content("guia"), article, block, ended, content("reservada")));

        publish(other, List.of(page("servicios")), List.of());
        Site foreign = site("ajeno", UUID.randomUUID(), Map.of());
        publish(foreign, List.of(page("inicio")), List.of());
        Site empty = site("vacio", instance, Map.of());
        when(sites.findAll()).thenReturn(List.of(foreign, main, other, empty));

        assertThat(service.sitemap(request)).extracting(CmsSeoService.SitemapEntry::url).containsExactly(
            "https://ejemplo.com/",
            "https://ejemplo.com/public/principal/nosotros",
            "https://ejemplo.com/public/principal/guia",
            "https://ejemplo.com/public/principal/casos",
            "https://ejemplo.com/public/otro");
        assertThat(new CmsSeoController(service).sitemap(request))
            .startsWith("<?xml")
            .contains("<url><loc>https://ejemplo.com/</loc><lastmod>2026-12-01</lastmod></url>");
        assertThat(new CmsSeoController(service).robots(request))
            .contains("Disallow: /admin\n", "Sitemap: https://ejemplo.com/sitemap.xml\n");
    }

    @Test
    void withoutSitesTheSitemapIsEmptyButValid() {
        when(sites.findAll()).thenReturn(List.of());
        assertThat(new CmsSeoController(service).sitemap(request)).contains("<urlset").endsWith("</urlset>\n");
    }

    private String image(String url) {
        Page about = page("nosotros");
        PageSeo seo = new PageSeo("", "", "", url);
        return service.forPage(main, about, List.of(about), seo, "es", request).imageUrl();
    }

    private CmsSeoService service(String publicUrl) {
        return new CmsSeoService(sites, pages, contents, structures, publicUrl);
    }

    private void publish(Site site, List<Page> published, List<Page> all) {
        when(pages.findBySiteIdAndInstanceIdAndIsPublishedAndIsPublic(site.getId(), site.getInstanceId(), true, true))
            .thenReturn(published);
        when(pages.findBySiteId(site.getId())).thenReturn(all);
    }

    private static ContentStructure structure(String code) {
        ContentStructure structure = new ContentStructure();
        ReflectionTestUtils.setField(structure, "id", UUID.randomUUID());
        structure.setCode(code);
        return structure;
    }

    private static Site site(String code, UUID instance, Map<String, Object> config) {
        Site site = new Site();
        ReflectionTestUtils.setField(site, "id", UUID.randomUUID());
        site.setInstanceId(instance);
        site.setCode(code);
        site.setName(code);
        site.setConfig(config);
        return site;
    }

    private static Page page(String slug) {
        Page page = new Page();
        ReflectionTestUtils.setField(page, "id", UUID.randomUUID());
        page.setSlug(slug);
        page.setTitle(slug);
        page.setIsPublic(true);
        page.setIsPublished(true);
        page.setStatus(Page.PageStatus.PUBLISHED);
        return page;
    }

    private static Content content(String slug) {
        Content content = new Content();
        ReflectionTestUtils.setField(content, "id", UUID.randomUUID());
        content.setSlug(slug);
        content.setTitle(slug);
        content.setStatus(Content.ContentStatus.PUBLISHED);
        return content;
    }
}
