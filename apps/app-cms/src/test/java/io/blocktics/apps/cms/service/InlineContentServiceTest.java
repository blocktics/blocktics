package io.blocktics.apps.cms.service;

import io.blocktics.apps.cms.domain.Content;
import io.blocktics.apps.cms.domain.ContentStructure;
import io.blocktics.apps.cms.domain.ContentTranslation;
import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.dto.ContentDto;
import io.blocktics.apps.cms.dto.InlineContent;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.repository.ContentStructureRepository;
import io.blocktics.apps.cms.repository.PageRepository;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.TenantContext;
import io.blocktics.platform.security.AccessService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** RULE-CONTENT-009: contenidos editados desde la página. */
class InlineContentServiceTest {

    private static final String WRITE = "cms:content:write";

    private final UUID instanceId = UUID.randomUUID();
    private final UUID siteId = UUID.randomUUID();
    private final ContentService contentService = mock(ContentService.class);
    private final ContentTemplateService templateService = mock(ContentTemplateService.class);
    private final ContentRenderService renderService = mock(ContentRenderService.class);
    private final CmsI18nService i18nService = mock(CmsI18nService.class);
    private final ContentStructureRepository structureRepository = mock(ContentStructureRepository.class);
    private final ContentRepository contentRepository = mock(ContentRepository.class);
    private final PageRepository pageRepository = mock(PageRepository.class);
    private final SiteRepository siteRepository = mock(SiteRepository.class);
    private final PlatformAPI platformAPI = mock(PlatformAPI.class);
    private final AccessService access = mock(AccessService.class);

    private InlineContentService service;
    private Content content;

    @BeforeEach
    void setUp() {
        TenantContext tenant = mock(TenantContext.class);
        when(tenant.instanceId()).thenReturn(instanceId);
        when(platformAPI.currentTenant()).thenReturn(tenant);

        Site site = new Site();
        ReflectionTestUtils.setField(site, "id", siteId);
        site.setInstanceId(instanceId);
        site.setLocale("es");
        site.setSupportedLocales("es,en");
        when(siteRepository.findByIdAndInstanceId(siteId, instanceId)).thenReturn(Optional.of(site));

        ContentStructure structure = new ContentStructure();
        ReflectionTestUtils.setField(structure, "id", UUID.randomUUID());
        structure.setInstanceId(instanceId);
        structure.setName("Banner");
        structure.setFields(List.of(
            Map.of("name", "titulo", "label", "Título", "type", "text", "required", true),
            Map.of("name", "imagen", "label", "Imagen", "type", "image", "required", false)));
        when(structureRepository.findByIdAndInstanceId(structure.getId(), instanceId)).thenReturn(Optional.of(structure));

        content = new Content();
        ReflectionTestUtils.setField(content, "id", UUID.randomUUID());
        content.setInstanceId(instanceId);
        content.setSiteId(siteId);
        content.setTitle("Portada");
        content.setSeoTitle("SEO");
        content.setTags("a,b");
        content.setStatus(Content.ContentStatus.DRAFT);
        content.setContentVersion(3);
        content.setStructureId(structure.getId());
        content.setTemplateId(UUID.randomUUID());
        content.setData(Map.of("titulo", "Hola", "imagen", "/a.png"));
        when(contentRepository.findByIdAndInstanceId(content.getId(), instanceId)).thenReturn(Optional.of(content));

        service = new InlineContentService(contentService,
            new ContentStructureService(structureRepository, null, contentRepository, siteRepository, platformAPI),
            templateService, renderService, i18nService, contentRepository, pageRepository, siteRepository, platformAPI, access);
        when(access.can("cms:content:read", siteId)).thenReturn(true);
        when(access.can(WRITE, siteId)).thenReturn(true);
    }

    private static InlineContent.SaveRequest request(String title, Map<String, Object> data, String locale, String version, boolean publish) {
        return new InlineContent.SaveRequest(title, null, null, null, null, data, locale, version, publish);
    }

    @Test
    void savingKeepsWhatTheEditorDoesNotShow() {
        service.save(siteId, content.getId(), request("Nueva", Map.of("titulo", "Chao"), "", "3", false), "es");

        ArgumentCaptor<ContentDto> saved = ArgumentCaptor.forClass(ContentDto.class);
        verify(contentService).update(eq(content.getId()), saved.capture());
        assertThat(saved.getValue().getTitle()).isEqualTo("Nueva");
        assertThat(saved.getValue().getData()).containsEntry("titulo", "Chao");
        assertThat(saved.getValue().getSeoTitle()).isEqualTo("SEO");
        assertThat(saved.getValue().getTags()).isEqualTo("a,b");
        assertThat(saved.getValue().getSiteId()).isEqualTo(siteId);
        verify(contentService, never()).publish(any());
    }

    @Test
    void rejectsAnOutdatedVersion() {
        assertThatThrownBy(() -> service.save(siteId, content.getId(), request("Nueva", Map.of(), "", "2", false), "es"))
            .isInstanceOf(OptimisticLockingFailureException.class);
        verify(contentService, never()).update(any(), any());
    }

    @Test
    void publishingNeedsItsOwnPermission() {
        assertThatThrownBy(() -> service.save(siteId, content.getId(), request("Nueva", Map.of(), "", "3", true), "es"))
            .isInstanceOf(AccessDeniedException.class);
        verify(contentService, never()).update(any(), any());

        when(access.can("cms:content:publish", siteId)).thenReturn(true);
        service.save(siteId, content.getId(), request("Nueva", Map.of("titulo", "Chao"), "", "3", true), "es");
        verify(contentService).publish(content.getId());
    }

    @Test
    void globalContentNeedsAGlobalRole() {
        content.setSiteId(null);
        assertThatThrownBy(() -> service.detail(siteId, content.getId(), "")).isInstanceOf(AccessDeniedException.class);

        when(access.can(WRITE, null)).thenReturn(true);
        assertThat(service.detail(siteId, content.getId(), "").global()).isTrue();
    }

    @Test
    void contentOfAnotherSiteOrInstanceIsNotFound() {
        content.setSiteId(UUID.randomUUID());
        assertThatThrownBy(() -> service.detail(siteId, content.getId(), "")).isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> service.list(UUID.randomUUID())).isInstanceOf(NoSuchElementException.class);
    }

    @Test
    void readingNeedsPermissionOnTheSiteOfThePage() {
        when(access.can("cms:content:read", siteId)).thenReturn(false);
        assertThatThrownBy(() -> service.list(siteId)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void detailListsThePagesThatShowTheContent() {
        Page with = new Page();
        with.setTitle("Inicio");
        with.setLayoutData("{\"id\":\"" + content.getId() + "\"}");
        Page without = new Page();
        without.setTitle("Contacto");
        when(pageRepository.findBySiteIdAndInstanceIdOrderByOrderIndexAscTitleAsc(siteId, instanceId)).thenReturn(List.of(with, without));

        InlineContent.Detail detail = service.detail(siteId, content.getId(), "");
        assertThat(detail.pages()).containsExactly("Inicio");
        assertThat(detail.version()).isEqualTo("3");
        assertThat(detail.languages()).extracting(InlineContent.Language::code).containsExactly("", "en");
    }

    @Test
    void translationStoresOnlyWhatDiffersFromTheSiteLanguage() {
        ContentTranslation previous = new ContentTranslation();
        previous.setLocale("en");
        previous.setBody("cuerpo");
        previous.setData(new LinkedHashMap<>(Map.of("titulo", "Old", "categoria", "News")));
        when(i18nService.findContentTranslation(content.getId(), "en", "es")).thenReturn(Optional.of(previous));

        InlineContent.SaveRequest request = new InlineContent.SaveRequest("Home", "", "News", null, null,
            Map.of("titulo", "Hello", "imagen", "/a.png"), "en", "en:0", false);
        service.save(siteId, content.getId(), request, "en");

        verify(i18nService).saveContentTranslation(instanceId, content.getId(), "en", "Home", null, "cuerpo",
            Map.of("titulo", "Hello", "categoria", "News"));
        verify(contentService, never()).update(any(), any());
    }

    @Test
    void emptyTranslatedFieldFallsBackToTheSiteLanguage() {
        when(i18nService.findContentTranslation(content.getId(), "en", "es")).thenReturn(Optional.empty());
        service.save(siteId, content.getId(), request("Home", Map.of("titulo", ""), "en", "", false), "en");
        verify(i18nService).saveContentTranslation(instanceId, content.getId(), "en", "Home", null, null, Map.of());
    }

    @Test
    void aVariantOfTheSiteLanguageIsNotATranslation() {
        for (String[] locales : new String[][] {{"es-CO", "es", "es"}, {"es", "es-CO,en", "es-CO"}}) {
            Site site = siteRepository.findByIdAndInstanceId(siteId, instanceId).orElseThrow();
            site.setLocale(locales[0]);
            site.setSupportedLocales(locales[1]);

            assertThat(service.detail(siteId, content.getId(), locales[2]).locale()).isEmpty();
            service.save(siteId, content.getId(), request("Nueva", Map.of("titulo", "Chao"), locales[2], "3", false), locales[2]);
        }
        verify(contentService, times(2)).update(eq(content.getId()), any());
        verify(i18nService, never()).saveContentTranslation(any(), any(), any(), any(), any(), any(), any());
        assertThat(service.detail(siteId, content.getId(), "").languages())
            .extracting(InlineContent.Language::code).containsExactly("", "en");
    }

    @Test
    void rejectsALanguageTheSiteDoesNotHave() {
        assertThatThrownBy(() -> service.detail(siteId, content.getId(), "fr")).isInstanceOf(IllegalArgumentException.class);
    }
}
