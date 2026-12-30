package io.blocktics.apps.cms.service;

import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.dto.PageDto;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.repository.PageRepository;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.TenantContext;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** La página nueva respeta el estado elegido en el formulario. */
class PageServiceCreateStatusTest {

    private Page created(Page.PageStatus status) {
        UUID siteId = UUID.randomUUID();
        UUID instanceId = UUID.randomUUID();
        PageRepository pages = mock(PageRepository.class);
        SiteRepository sites = mock(SiteRepository.class);
        PlatformAPI platform = mock(PlatformAPI.class);
        when(platform.currentTenant()).thenReturn(new TenantContext(instanceId, "localhost", null));
        when(sites.findByIdAndInstanceId(siteId, instanceId)).thenReturn(Optional.of(new Site()));
        when(pages.save(any(Page.class))).thenAnswer(inv -> inv.getArgument(0));
        PageDto dto = new PageDto();
        dto.setSiteId(siteId);
        dto.setAuthorId(UUID.randomUUID());
        dto.setTitle("Nueva");
        dto.setStatus(status);

        new PageService(pages, sites, mock(ContentRepository.class), platform).create(dto);

        ArgumentCaptor<Page> saved = ArgumentCaptor.forClass(Page.class);
        verify(pages).save(saved.capture());
        return saved.getValue();
    }

    @Test
    void publishesWhenAsked() {
        Page page = created(Page.PageStatus.PUBLISHED);
        assertThat(page.getStatus()).isEqualTo(Page.PageStatus.PUBLISHED);
        assertThat(page.getIsPublished()).isTrue();
        assertThat(page.getPublishedAt()).isNotNull();
    }

    @Test
    void staysAsDraftOtherwise() {
        for (Page.PageStatus status : new Page.PageStatus[]{null, Page.PageStatus.DRAFT}) {
            Page page = created(status);
            assertThat(page.getStatus()).isEqualTo(Page.PageStatus.DRAFT);
            assertThat(page.getIsPublished()).isFalse();
        }
    }
}
