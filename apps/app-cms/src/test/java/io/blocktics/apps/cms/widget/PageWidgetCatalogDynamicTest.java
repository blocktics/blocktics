package io.blocktics.apps.cms.widget;

import io.blocktics.platform.widget.PageWidgetDefinition;
import io.blocktics.platform.widget.PageWidgetProvider;
import io.blocktics.platform.widget.PageWidgetRenderContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PageWidgetCatalogDynamicTest {

    @Test
    void registersAndUnregistersDynamicWidgetProviderWithoutAffectingCoreWidgets() {
        PageWidgetCatalog catalog = new PageWidgetCatalog();
        int initialCount = catalog.findAll().size();
        assertTrue(initialCount > 0);

        PageWidgetProvider dynamicProvider = new PageWidgetProvider() {
            @Override
            public List<PageWidgetDefinition> definitions() {
                return List.of(new PageWidgetDefinition(
                    "ciudad-places-map",
                    "Mapa de Lugares",
                    "Ciudad Digital",
                    "Mapa interactivo de lugares",
                    "map-pin",
                    List.of("main"),
                    Map.of(),
                    List.of(),
                    List.of("title"),
                    "<div>{{title}}</div>"
                ));
            }

            @Override
            public void enrichContext(String widgetCode, PageWidgetRenderContext ctx, Map<String, Object> model) {
                model.put("title", "Mi ciudad");
            }
        };

        catalog.registerProvider("ciudad-places-web", dynamicProvider);
        assertTrue(catalog.findByCode("ciudad-places-map").isPresent());
        assertTrue(catalog.findProviderByCode("ciudad-places-map").isPresent());
        assertEquals(initialCount + 1, catalog.findAll().size());

        catalog.unregisterByOwner("ciudad-places-web");
        assertTrue(catalog.findByCode("ciudad-places-map").isEmpty());
        assertTrue(catalog.findProviderByCode("ciudad-places-map").isEmpty());
        assertEquals(initialCount, catalog.findAll().size());
    }
}
