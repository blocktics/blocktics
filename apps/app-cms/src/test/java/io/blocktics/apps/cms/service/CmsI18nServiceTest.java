package io.blocktics.apps.cms.service;

import io.blocktics.apps.cms.domain.PageTranslation;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.repository.ContentTranslationRepository;
import io.blocktics.apps.cms.repository.PageRepository;
import io.blocktics.apps.cms.repository.PageTranslationRepository;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CmsI18nServiceTest {

    @Test
    void resolvesLocaleInCascadeOrder() {
        CmsI18nService service = new CmsI18nService(
                mock(PageRepository.class),
                mock(ContentRepository.class),
                mock(PageTranslationRepository.class),
                mock(ContentTranslationRepository.class)
        );

        Site site = new Site();
        site.setLocale("es-CO");
        site.setSupportedLocales("es-CO,en,pt");

        HttpServletRequest req = mock(HttpServletRequest.class);
        when(req.getCookies()).thenReturn(new Cookie[]{new Cookie(CmsI18nService.LOCALE_COOKIE, "pt")});
        when(req.getHeader("Accept-Language")).thenReturn("en-US,en;q=0.9");

        // Explicit param wins
        assertThat(service.resolveLocale(site, "en-GB", req)).isEqualTo("en");
        // Cookie wins over Accept-Language
        assertThat(service.resolveLocale(site, null, req)).isEqualTo("pt");
        // Accept-Language wins when no cookie
        when(req.getCookies()).thenReturn(null);
        assertThat(service.resolveLocale(site, null, req)).isEqualTo("en");
        // Default site locale when unsupported
        when(req.getHeader("Accept-Language")).thenReturn("ja-JP");
        assertThat(service.resolveLocale(site, null, req)).isEqualTo("es-CO");

        Map<String, String> alternates = service.buildAlternateUrls(site, "/public/demo/inicio");
        assertThat(alternates).containsKeys("es-CO", "en", "pt");
    }

    @Test
    void fallsBackToBaseLanguageForPageTranslation() {
        PageTranslationRepository pageTrRepo = mock(PageTranslationRepository.class);
        CmsI18nService service = new CmsI18nService(
                mock(PageRepository.class),
                mock(ContentRepository.class),
                pageTrRepo,
                mock(ContentTranslationRepository.class)
        );
        UUID pageId = UUID.randomUUID();
        PageTranslation enTr = new PageTranslation();
        enTr.setLocale("en");
        enTr.setTitle("Home");

        when(pageTrRepo.findByPageIdAndLocaleIgnoreCase(pageId, "en-US")).thenReturn(Optional.empty());
        when(pageTrRepo.findByPageIdAndLocaleIgnoreCase(pageId, "en")).thenReturn(Optional.of(enTr));

        Optional<PageTranslation> result = service.findPageTranslation(pageId, "en-US", "es-CO");
        assertThat(result).isPresent();
        assertThat(result.get().getTitle()).isEqualTo("Home");
    }
}
