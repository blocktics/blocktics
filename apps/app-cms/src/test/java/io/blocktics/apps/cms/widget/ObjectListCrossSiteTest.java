package io.blocktics.apps.cms.widget;

import io.blocktics.apps.cms.widget.provider.ObjectWidgetProvider;
import io.blocktics.platform.api.ObjectDataAPI;
import io.blocktics.platform.widget.PageWidgetRenderContext;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** ADR-0057 §15: object-list con siteItemField lee también los registros de otros sitios que nombran a este. */
class ObjectListCrossSiteTest {

    private final UUID instance = UUID.randomUUID();
    private final UUID libreria = UUID.randomUUID();
    private final UUID kiosco = UUID.randomUUID();
    private final UUID own = UUID.randomUUID();
    private final UUID cross = UUID.randomUUID();

    private ObjectDataAPI api() {
        ObjectDataAPI api = mock(ObjectDataAPI.class);
        when(api.findPublishedObject(instance, "pedido")).thenReturn(Optional.of(new ObjectDataAPI.ObjectSummary(
            "pedido", "Pedido", "Pedidos", "obj_x", List.of(
                Map.of("name", "numero", "label", "Número", "type", "text"),
                Map.of("name", "items", "label", "Productos", "type", "repeatable")))));
        List<Map<String, Object>> rows = List.of(
            Map.of("id", own, "site_id", libreria, "numero", "PED-1"),
            Map.of("id", cross, "site_id", kiosco, "numero", "PED-2"));
        when(api.queryEntries(eq(instance), eq(libreria), eq("pedido"), any(), eq("items.marca"), eq("libreria")))
            .thenReturn(new ObjectDataAPI.EntryPage(rows, 2, 0, 100, 1));
        return api;
    }

    private Map<String, Object> render(ObjectDataAPI api, Map<String, Object> config) {
        PageWidgetRenderContext rc = new PageWidgetRenderContext(instance, libreria, "libreria", "LM", "",
            UUID.randomUUID(), "pedidos", "Pedidos", "", "/private/libreria", true, config, Map.of());
        Map<String, Object> ctx = new HashMap<>();
        new ObjectWidgetProvider().enrichContextWithApi("object-list", rc, ctx, api);
        return ctx;
    }

    @SuppressWarnings("unchecked")
    private Map<UUID, Map<String, Object>> entries(Map<String, Object> ctx) {
        Map<UUID, Map<String, Object>> byId = new HashMap<>();
        for (Map<String, Object> e : (List<Map<String, Object>>) ctx.get("entries")) byId.put(UUID.fromString(e.get("id").toString()), e);
        return byId;
    }

    private Map<String, Object> config(boolean crossSiteUpdate) {
        Map<String, Object> config = new HashMap<>();
        config.put("objectCode", "pedido");
        config.put("siteItemField", "items.marca");
        config.put("rowActionWorkflowSlug", "gestionar-pedido");
        if (crossSiteUpdate) config.put(ObjectWidgetProvider.CROSS_SITE_UPDATE, true);
        return config;
    }

    @Test
    void entriesOfOtherSitesAreMarkedAndHaveNoActionWithoutGlobalUpdate() {
        ObjectDataAPI api = api();
        Map<UUID, Map<String, Object>> byId = entries(render(api, config(false)));

        assertThat(byId.get(own).get("_otherSite")).isEqualTo(false);
        assertThat(byId.get(own).get("_rowActionUrl").toString()).contains("/w/gestionar-pedido/embed").contains(own.toString());
        assertThat(byId.get(cross).get("_otherSite")).isEqualTo(true);
        assertThat(byId.get(cross).get("_rowActionUrl")).isEqualTo("");
        verify(api, never()).queryEntries(eq(instance), eq(libreria), eq("pedido"), any());
    }

    @Test
    void withGlobalUpdateEntriesOfOtherSitesKeepTheirAction() {
        Map<UUID, Map<String, Object>> byId = entries(render(api(), config(true)));

        assertThat(byId.get(cross).get("_rowActionUrl").toString()).contains(cross.toString());
    }

    @Test
    void withoutSiteItemFieldItIsTheUsualSiteQuery() {
        ObjectDataAPI api = api();
        when(api.queryEntries(eq(instance), eq(libreria), eq("pedido"), any()))
            .thenReturn(new ObjectDataAPI.EntryPage(List.of(), 0, 0, 100, 1));
        Map<String, Object> config = config(false);
        config.remove("siteItemField");

        render(api, config);

        verify(api).queryEntries(eq(instance), eq(libreria), eq("pedido"), any());
        verify(api, never()).queryEntries(any(), any(), any(), any(), any(), any());
    }
}
