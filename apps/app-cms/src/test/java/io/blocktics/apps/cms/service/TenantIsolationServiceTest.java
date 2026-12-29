package io.blocktics.apps.cms.service;

import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.dto.ContentDto;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.repository.ContentVersionRepository;
import io.blocktics.apps.cms.repository.PageRepository;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TenantIsolationServiceTest {

    private final UUID tenantA = UUID.randomUUID();
    private final UUID tenantB = UUID.randomUUID();

    @Mock private PlatformAPI platformAPI;
    @Mock private PageRepository pageRepository;
    @Mock private SiteRepository siteRepository;
    @Mock private ContentRepository contentRepository;
    @Mock private ContentVersionRepository contentVersionRepository;

    private PageService pageService;
    private ContentService contentService;

    @BeforeEach
    void setUp() {
        lenient().when(platformAPI.currentTenant()).thenReturn(new TenantContext(tenantA, null, null));
        pageService = new PageService(pageRepository, siteRepository, contentRepository, platformAPI);
        contentService = new ContentService(contentRepository, contentVersionRepository, pageRepository, siteRepository, platformAPI);
    }

    @Test
    void shouldNotReadPageFromAnotherTenant() {
        UUID pageId = UUID.randomUUID();
        when(pageRepository.findByIdAndInstanceId(pageId, tenantA)).thenReturn(Optional.empty());

        pageService.findById(pageId);

        verify(pageRepository).findByIdAndInstanceId(pageId, tenantA);
        verify(pageRepository, never()).findById(pageId);
    }

    @Test
    void shouldRejectRequestedTenantDifferentFromAuthenticatedTenant() {
        assertThatThrownBy(() -> pageService.findByInstance(tenantB))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("no coincide");
        verifyNoInteractions(pageRepository);
    }

    @Test
    void shouldRejectContentPageFromAnotherTenant() {
        UUID pageId = UUID.randomUUID();
        ContentDto dto = new ContentDto();
        dto.setTitle("Contenido");
        dto.setBody("Body");
        dto.setAuthorId(UUID.randomUUID());
        dto.setPageId(pageId);
        when(pageRepository.findByIdAndInstanceId(pageId, tenantA)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> contentService.create(dto))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Página no encontrada");
        verify(contentRepository, never()).save(any());
    }

    @Test
    void shouldRejectContentSiteFromAnotherTenant() {
        UUID siteId = UUID.randomUUID();
        ContentDto dto = new ContentDto();
        dto.setTitle("Contenido");
        dto.setBody("Body");
        dto.setAuthorId(UUID.randomUUID());
        dto.setSiteId(siteId);
        when(siteRepository.findByIdAndInstanceId(siteId, tenantA)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> contentService.create(dto))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("El sitio no pertenece al tenant actual");
        verify(contentRepository, never()).save(any());
    }

    @Test
    void shouldRejectLayoutWithContentFromAnotherTenantOrSite() {
        UUID pageId = UUID.randomUUID();
        UUID siteId = UUID.randomUUID();
        UUID externalContentId = UUID.randomUUID();

        Page page = new Page();
        org.springframework.test.util.ReflectionTestUtils.setField(page, "id", pageId);
        page.setSiteId(siteId);
        page.setInstanceId(tenantA);

        when(pageRepository.findByIdAndInstanceId(pageId, tenantA)).thenReturn(Optional.of(page));
        when(contentRepository.findBySiteIdAndInstanceIdAndIdInAndArchivedFalse(eq(siteId), eq(tenantA), any()))
            .thenReturn(java.util.List.of());

        String layout = "{\"template\":\"standard\",\"zones\":{\"hero\":[{\"id\":\"" + externalContentId + "\",\"type\":\"content\"}]}}";

        assertThatThrownBy(() -> pageService.updateLayout(pageId, layout))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("no pertenece al sitio");
    }

    @Test
    void shouldRejectLayoutExceedingSizeLimit() {
        UUID pageId = UUID.randomUUID();
        String hugeString = "a".repeat(500 * 1024 + 1);

        assertThatThrownBy(() -> pageService.updateLayout(pageId, hugeString))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("500 KB");
    }

    @Test
    void shouldPreserveLayoutDataWhenUpdatingPageMetadataWithoutLayout() {
        UUID pageId = UUID.randomUUID();
        String existingLayout = "{\"template\":\"standard\",\"zones\":{\"hero\":[],\"main\":[],\"sidebar\":[],\"footer\":[]}}";

        Page existing = new Page();
        org.springframework.test.util.ReflectionTestUtils.setField(existing, "id", pageId);
        existing.setInstanceId(tenantA);
        existing.setSiteId(UUID.randomUUID());
        existing.setTitle("Original");
        existing.setLayoutData(existingLayout);

        when(pageRepository.findByIdAndInstanceId(pageId, tenantA)).thenReturn(Optional.of(existing));
        when(pageRepository.save(any(Page.class))).thenAnswer(inv -> inv.getArgument(0));

        io.blocktics.apps.cms.dto.PageDto updateDto = new io.blocktics.apps.cms.dto.PageDto();
        updateDto.setTitle("Actualizada");
        updateDto.setLayoutData(null);

        var updated = pageService.update(pageId, updateDto);

        org.assertj.core.api.Assertions.assertThat(updated).isPresent();
        org.assertj.core.api.Assertions.assertThat(updated.get().getLayoutData()).isEqualTo(existingLayout);
    }

    @Test
    void shouldAllowSwitchingContentToGlobalOnUpdate() {
        UUID contentId = UUID.randomUUID();
        UUID siteId = UUID.randomUUID();

        io.blocktics.apps.cms.domain.Content existing = new io.blocktics.apps.cms.domain.Content();
        org.springframework.test.util.ReflectionTestUtils.setField(existing, "id", contentId);
        existing.setInstanceId(tenantA);
        existing.setSiteId(siteId);
        existing.setAuthorId(UUID.randomUUID());
        existing.setTitle("Banner Sitio");
        existing.setBody("Cuerpo");

        when(contentRepository.findByIdAndInstanceId(contentId, tenantA)).thenReturn(Optional.of(existing));
        when(contentRepository.save(any(io.blocktics.apps.cms.domain.Content.class))).thenAnswer(inv -> inv.getArgument(0));

        ContentDto updateDto = new ContentDto();
        updateDto.setTitle("Banner Global");
        updateDto.setBody("Cuerpo actualizado");
        updateDto.setSiteId(null);

        var updated = contentService.update(contentId, updateDto);

        org.assertj.core.api.Assertions.assertThat(updated).isPresent();
        org.assertj.core.api.Assertions.assertThat(updated.get().getSiteId()).isNull();
    }
}
