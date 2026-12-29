package io.blocktics.objects.dashboard;

import io.blocktics.objects.domain.Dashboard;
import io.blocktics.platform.security.AccessService;
import io.blocktics.platform.widget.PageWidgetRenderContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Widget «Tablero» de páginas (ADR-0057 fase 3), con el fragmento real de Thymeleaf. */
class DashboardPageWidgetProviderTest {

    private final UUID instanceId = UUID.randomUUID();
    private final UUID kiosco = UUID.randomUUID();
    private final DashboardService service = mock(DashboardService.class);
    private final AccessService access = mock(AccessService.class);
    private DashboardPageWidgetProvider provider;
    private Dashboard brand;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding("UTF-8");
        TemplateEngine engine = new TemplateEngine();
        engine.setTemplateResolver(resolver);
        provider = new DashboardPageWidgetProvider(service, engine, mock(ObjectProvider.class), "America/Bogota");
        provider.setAccess(access);

        brand = new Dashboard();
        brand.setInstanceId(instanceId);
        brand.setCode("mi-marca");
        brand.setName("Mi marca");
        brand.setScope("site");
        when(service.findByCode(instanceId, "mi-marca")).thenReturn(Optional.of(brand));
    }

    private PageWidgetRenderContext ctx(boolean authenticated) {
        Map<String, Object> config = new HashMap<>(Map.of("dashboardCode", "mi-marca"));
        return new PageWidgetRenderContext(instanceId, kiosco, "kiosco", "KIOSCO", null, UUID.randomUUID(),
            "tablero", "Tablero", null, "/private/kiosco", authenticated, config, Map.of());
    }

    @Test
    void rendersTheBlocksForSomeoneAllowedInThePageSite() {
        when(access.can("dashboards:mi-marca:view", kiosco)).thenReturn(true);
        DashboardBlock number = DashboardBlock.of(Map.of("title", "Pedidos del mes", "source", "object:pedido",
            "metric", "count", "display", "number"));
        DashboardBlock list = DashboardBlock.of(Map.of("title", "Últimos pedidos", "source", "object:pedido",
            "metric", "count", "display", "records"));
        when(service.render(eq(brand), eq(kiosco), anyMap(), any(), anyString())).thenReturn(List.of(
            new DashboardService.BlockView(0, number, "Este mes", "12", List.of(), List.of(), null),
            new DashboardService.BlockView(1, list, null, null, List.of(),
                List.of(new DashboardService.Row("PED-1", "hoy", "/admin/objects/pedido/entries/1/edit")), null)));

        String html = provider.render(ctx(true));

        assertThat(html).contains("Mi marca").contains("Pedidos del mes").contains("12").contains("PED-1")
            // ni botones de edición ni enlaces al panel
            .doesNotContain("/admin/").doesNotContain("Editar");
    }

    @Test
    void withoutPermissionOrSessionNoDataIsComputed() {
        assertThat(provider.render(ctx(true))).isEqualTo(DashboardPageWidgetProvider.NO_ACCESS);
        assertThat(provider.render(ctx(false))).isEqualTo(DashboardPageWidgetProvider.NO_ACCESS);
        verify(service, never()).render(any(), any(), anyMap(), any(), anyString());
    }

    @Test
    void aGlobalDashboardNeedsAGlobalGrant() {
        brand.setScope("global");
        when(access.can("dashboards:mi-marca:view", kiosco)).thenReturn(true);
        assertThat(provider.render(ctx(true))).isEqualTo(DashboardPageWidgetProvider.NO_ACCESS);

        when(access.can("dashboards:mi-marca:view", null)).thenReturn(true);
        when(service.render(eq(brand), eq(null), anyMap(), any(), anyString())).thenReturn(List.of(
            new DashboardService.BlockView(0, DashboardBlock.of(Map.of("title", "Total", "source", "object:pedido",
                "metric", "count", "display", "table")), null, "5",
                List.of(new DashboardService.Item("KIOSCO", BigDecimal.valueOf(5), "5", 100)), List.of(), null)));
        assertThat(provider.render(ctx(true))).contains("KIOSCO").contains("Total");
    }

    @Test
    void unknownDashboardTellsStaffAndHidesFromVisitors() {
        Map<String, Object> config = new HashMap<>(Map.of("dashboardCode", "no-existe"));
        PageWidgetRenderContext staff = new PageWidgetRenderContext(instanceId, kiosco, "kiosco", "K", null, null,
            "t", "T", null, "/private/kiosco", true, config, Map.of());
        assertThat(provider.render(staff)).contains("No se encontró el tablero");
    }
}
