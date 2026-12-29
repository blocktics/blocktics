package io.blocktics.apps.cms.widget;

import io.blocktics.apps.cms.domain.CmsNavigationMenu;
import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.service.CmsNavigationMenuService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NavigationTreeServiceTest {

    @Mock private CmsNavigationMenuService customMenuService;

    private NavigationTreeService service;
    private Site site;
    private Page home, platform, arch, widgets, contact;

    @BeforeEach
    void setUp() {
        service = new NavigationTreeService(customMenuService);
        site = new Site();
        ReflectionTestUtils.setField(site, "id", UUID.randomUUID());
        site.setInstanceId(UUID.randomUUID());
        site.setCode("blocktics");

        home = page("Inicio", "inicio", 1, null);
        platform = page("Plataforma", "plataforma", 2, null);
        arch = page("Arquitectura", "arquitectura", 1, platform);
        widgets = page("Widgets ADT", "widgets", 2, platform);
        contact = page("Contacto", "contacto", 3, null);
    }

    @Test
    @SuppressWarnings("unchecked")
    void sortsByOrderIndexAndBuildsHierarchyWithActiveBranch() {
        // Entradas desordenadas a propósito
        List<Page> unsorted = List.of(contact, widgets, platform, arch, home);

        List<Map<String, Object>> tree = service.buildNavNodes(
                site, widgets, unsorted, "/public/blocktics",
                Map.of("source", "pages", "rootMode", "root", "maxDepth", "2")
        );

        assertThat(tree).extracting(n -> n.get("slug")).containsExactly("inicio", "plataforma", "contacto");

        Map<String, Object> platformNode = tree.get(1);
        assertThat(platformNode.get("activeBranch")).isEqualTo(true);
        assertThat(platformNode.get("hasChildren")).isEqualTo(true);

        List<Map<String, Object>> children = (List<Map<String, Object>>) platformNode.get("children");
        assertThat(children).extracting(n -> n.get("slug")).containsExactly("arquitectura", "widgets");
        assertThat(children.get(1).get("active")).isEqualTo(true);
    }

    @Test
    void supportsCurrentRootAndPageSlugModes() {
        List<Page> all = List.of(home, platform, arch, widgets, contact);

        List<Map<String, Object>> currentRoot = service.buildNavNodes(
                site, widgets, all, "/public/blocktics",
                Map.of("source", "pages", "rootMode", "current-root", "maxDepth", "2")
        );
        assertThat(currentRoot).extracting(n -> n.get("slug")).containsExactly("arquitectura", "widgets");

        List<Map<String, Object>> fromSlug = service.buildNavNodes(
                site, home, all, "/public/blocktics",
                Map.of("source", "pages", "rootMode", "page-slug", "rootPageSlug", "plataforma", "maxDepth", "2")
        );
        assertThat(fromSlug).extracting(n -> n.get("slug")).containsExactly("arquitectura", "widgets");
    }

    @Test
    void rendersCustomMenuWithNestedChildren() {
        CmsNavigationMenu menu = new CmsNavigationMenu();
        menu.setCode("legal");
        menu.setItemsJson("[{\"label\":\"Privacidad\",\"pageSlug\":\"privacidad\",\"children\":[]},{\"label\":\"Docs\",\"url\":\"https://docs.blocktics.io\",\"openInNewTab\":true,\"children\":[]}]");

        when(customMenuService.findActiveByCode(site.getInstanceId(), site.getId(), "legal")).thenReturn(Optional.of(menu));
        when(customMenuService.parseItems(menu.getItemsJson())).thenReturn(List.of(
                new CmsNavigationMenuService.MenuItemSpec("Privacidad", null, "privacidad", false, List.of()),
                new CmsNavigationMenuService.MenuItemSpec("Docs", "https://docs.blocktics.io", null, true, List.of())
        ));

        List<Map<String, Object>> nodes = service.buildNavNodes(
                site, home, List.of(home), "/public/blocktics",
                Map.of("source", "custom-menu", "menuCode", "legal", "maxDepth", "2")
        );

        assertThat(nodes).hasSize(2);
        assertThat(nodes.get(0).get("url")).isEqualTo("/public/blocktics/privacidad");
        assertThat(nodes.get(1).get("url")).isEqualTo("https://docs.blocktics.io");
        assertThat(nodes.get(1).get("target")).isEqualTo("_blank");
    }

    private Page page(String title, String slug, int order, Page parent) {
        Page p = new Page();
        ReflectionTestUtils.setField(p, "id", UUID.randomUUID());
        p.setTitle(title);
        p.setSlug(slug);
        p.setOrderIndex(order);
        p.setParentPage(parent);
        p.setIsPublic(true);
        return p;
    }
}
