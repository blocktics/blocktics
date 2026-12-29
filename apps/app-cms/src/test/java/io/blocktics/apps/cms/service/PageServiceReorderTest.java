package io.blocktics.apps.cms.service;

import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.repository.PageRepository;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.platform.api.PlatformAPI;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Árbol de páginas con arrastrar y soltar (ADR-0056, fase 3). */
class PageServiceReorderTest {

    private final UUID siteId = UUID.randomUUID();
    private PageRepository pageRepository;
    private PageService service;
    private Page home, about, team, secret;

    @BeforeEach
    void setUp() {
        pageRepository = mock(PageRepository.class);
        service = new PageService(pageRepository, mock(SiteRepository.class), mock(ContentRepository.class), mock(PlatformAPI.class));
        home = page(true);
        about = page(true);
        team = page(true);
        team.setParentPage(about);
        secret = page(false);
        when(pageRepository.findBySiteId(siteId)).thenReturn(List.of(home, about, team, secret));
        when(pageRepository.save(any(Page.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private Page page(boolean isPublic) {
        Page p = new Page();
        try {
            java.lang.reflect.Field id = io.blocktics.platform.persistence.BaseEntity.class.getDeclaredField("id");
            id.setAccessible(true);
            id.set(p, UUID.randomUUID());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        p.setSiteId(siteId);
        p.setIsPublic(isPublic);
        p.setOrderIndex(0);
        return p;
    }

    @Test
    void movesAPageUnderAnotherAndRenumbersSiblings() {
        int changed = service.reorderTree(siteId, List.of(
            new PageService.TreePosition(about.getId(), null, 1),
            new PageService.TreePosition(home.getId(), about.getId(), 1),
            new PageService.TreePosition(team.getId(), about.getId(), 2)
        ));
        assertThat(changed).isEqualTo(3);
        assertThat(home.getParentPage()).isSameAs(about);
        assertThat(team.getOrderIndex()).isEqualTo(2);
        assertThat(about.getParentPage()).isNull();
    }

    @Test
    void rejectsCycles() {
        assertThatThrownBy(() -> service.reorderTree(siteId, List.of(
            new PageService.TreePosition(about.getId(), team.getId(), 1)
        ))).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("ciclo");
        verify(pageRepository, never()).save(any());
    }

    @Test
    void rejectsMixingPublicAndPrivatePages() {
        assertThatThrownBy(() -> service.reorderTree(siteId, List.of(
            new PageService.TreePosition(home.getId(), null, 1),
            new PageService.TreePosition(secret.getId(), null, 2)
        ))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsPagesFromAnotherSite() {
        assertThatThrownBy(() -> service.reorderTree(siteId, List.of(
            new PageService.TreePosition(UUID.randomUUID(), null, 1)
        ))).isInstanceOf(IllegalArgumentException.class);
    }
}
