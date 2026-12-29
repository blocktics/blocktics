package io.blocktics.apps.cms.widget;

import io.blocktics.apps.cms.service.CmsNavigationMenuService.MenuItemSpec;
import io.blocktics.platform.security.AccessService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** ADR-0057 fase 3: widgets de objetos en páginas privadas y menús personalizados. */
class PrivatePageAccessTest {

    private final UUID portal = UUID.randomUUID();
    private final UUID kiosco = UUID.randomUUID();
    private final UUID libreria = UUID.randomUUID();

    private PageWidgetRenderService service(AccessService access) {
        PageWidgetRenderService s = new PageWidgetRenderService(null, null, null, null);
        s.setAccess(access);
        return s;
    }

    @Test
    void objectWidgetOnAPageSiteNeedsReadInThatSite() {
        AccessService access = mock(AccessService.class);
        when(access.can("objects:pedido:read", kiosco)).thenReturn(true);
        PageWidgetRenderService s = service(access);

        assertThat(s.objectWidgetSite("pedido", false, kiosco)).isEqualTo(kiosco);
        assertThat(s.objectWidgetSite("pedido", false, libreria)).isNull();
    }

    @Test
    void allSitesWidgetShowsEverythingOnlyWithAGlobalPermission() {
        AccessService global = mock(AccessService.class);
        when(global.can("objects:pedido:read", null)).thenReturn(true);
        assertThat(service(global).objectWidgetSite("pedido", true, portal)).isEqualTo(PageWidgetRenderService.ALL_SITES);

        AccessService oneBrand = mock(AccessService.class);
        when(oneBrand.sitesWhere("objects:pedido:read")).thenReturn(Set.of(kiosco));
        assertThat(service(oneBrand).objectWidgetSite("pedido", true, portal)).isEqualTo(kiosco);

        AccessService none = mock(AccessService.class);
        when(none.sitesWhere("objects:pedido:read")).thenReturn(Set.of());
        assertThat(service(none).objectWidgetSite("pedido", true, portal)).isNull();
    }

    @Test
    void withoutAccessServiceOrWithABadCodeNothingIsShown() {
        assertThat(service(null).objectWidgetSite("pedido", false, kiosco)).isNull();
        assertThat(service(mock(AccessService.class)).objectWidgetSite("mal código", false, kiosco)).isNull();
    }

    @Test
    void customMenuDropsLinksToHiddenPagesButKeepsExternalLinks() {
        List<MenuItemSpec> items = List.of(
            new MenuItemSpec("Pedidos", null, "pedidos", false, null),
            new MenuItemSpec("Ajustes", null, "ajustes", false, null),
            new MenuItemSpec("Web", "https://ejemplo.test", null, true,
                List.of(new MenuItemSpec("Oculta", null, "ajustes", false, null))));

        List<MenuItemSpec> visible = NavigationTreeService.onlyVisible(items, Set.of("pedidos"));

        assertThat(visible).extracting(MenuItemSpec::label).containsExactly("Pedidos", "Web");
        assertThat(visible.get(1).children()).isEmpty();
    }
}
