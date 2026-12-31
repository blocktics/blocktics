package io.blocktics.apps.cms.widget;

import io.blocktics.apps.cms.domain.Content;
import io.blocktics.apps.cms.domain.ContentTranslation;
import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.PageTranslation;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.dto.PageLayoutDto;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.service.CmsDisplayTemplateService;
import io.blocktics.apps.cms.service.CmsI18nService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** RULE-CONTENT-008: los widgets muestran la página, el menú y los contenidos en el idioma del visitante. */
class WidgetPageTranslationTest {

    private final CmsI18nService i18n = mock(CmsI18nService.class);
    private final ContentRepository contents = mock(ContentRepository.class);
    private final Site site = new Site();
    private final Page page = new Page();
    private PageWidgetRenderService service;

    @BeforeEach
    void setUp() {
        CmsDisplayTemplateService templates = mock(CmsDisplayTemplateService.class);
        when(templates.resolveTemplateBody(any(), any(), any(), any())).thenReturn(Optional.empty());
        service = new PageWidgetRenderService(new PageWidgetCatalog(), templates, new AdtTemplateEngine(), contents);
        service.setI18n(i18n);

        ReflectionTestUtils.setField(site, "id", UUID.randomUUID());
        site.setInstanceId(UUID.randomUUID());
        site.setCode("clinica");
        site.setName("Clínica");
        site.setLocale("es");
        ReflectionTestUtils.setField(page, "id", UUID.randomUUID());
        page.setSlug("servicios");
        page.setTitle("Servicios");
        page.setDescription("Lo que hacemos");
        when(i18n.findPageTranslation(any(), any(), any())).thenReturn(Optional.empty());
        when(i18n.findContentTranslation(any(), any(), any())).thenReturn(Optional.empty());
        when(i18n.pageTitlesBySlug(any(), any(), any())).thenReturn(Map.of());
    }

    @Test
    void headerAndMenuUseThePageTranslation() {
        PageTranslation tr = new PageTranslation();
        tr.setTitle("Services");
        tr.setDescription("What we do");
        when(i18n.findPageTranslation(page.getId(), "en", "es")).thenReturn(Optional.of(tr));
        when(i18n.pageTitlesBySlug(any(), eq("en"), eq("es"))).thenReturn(Map.of("servicios", "Services"));

        assertThat(render("breadcrumbs-header", Map.of(), "en")).contains("Services", "What we do").doesNotContain("Servicios");
        assertThat(render("site-nav", Map.of("orientation", "vertical"), "en"))
                .contains("Services", "Side navigation").doesNotContain("Servicios");
        assertThat(render("breadcrumbs-header", Map.of(), "es")).contains("Servicios", "Lo que hacemos");
    }

    @Test
    void contentListTranslatesTextsAndKeepsTheCategoryFilter() {
        Content guide = new Content();
        ReflectionTestUtils.setField(guide, "id", UUID.randomUUID());
        guide.setTitle("Guía inicial");
        guide.setExcerpt("Resumen");
        guide.setSlug("guia");
        guide.setCategory("Guías");
        guide.setStatus(Content.ContentStatus.PUBLISHED);
        when(contents.findForSiteIncludingGlobal(site.getId(), site.getInstanceId())).thenReturn(List.of(guide));
        ContentTranslation tr = new ContentTranslation();
        tr.setTitle("First guide");
        tr.setSummary("Summary");
        tr.setData(Map.of("categoria", "Guides"));
        when(i18n.findContentTranslation(guide.getId(), "en", "es")).thenReturn(Optional.of(tr));
        Map<String, Object> config = Map.of("title", "Learn more", "category", "Guías");

        assertThat(render("content-list", config, "en"))
                .contains("First guide", "Summary", "Guides", "Read more").doesNotContain("Guía", "Leer más");
        assertThat(render("content-list", config, "es")).contains("Guía inicial", "Guías", "Leer más");
    }

    private String render(String code, Map<String, Object> config, String locale) {
        PageLayoutDto.LayoutItemDto item = new PageLayoutDto.LayoutItemDto();
        item.setType("widget");
        item.setWidgetCode(code);
        item.setConfig(config);
        return service.renderWidget(item, site, page, List.of(page), "/public/clinica", false, locale);
    }
}
