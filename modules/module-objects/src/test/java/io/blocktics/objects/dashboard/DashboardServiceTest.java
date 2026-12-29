package io.blocktics.objects.dashboard;

import io.blocktics.objects.domain.Dashboard;
import io.blocktics.objects.repository.DashboardRepository;
import io.blocktics.platform.api.DashboardDataProvider;
import io.blocktics.platform.api.PlatformAPI;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DashboardServiceTest {

    @SuppressWarnings("unchecked")
    @Test
    void rendersEachBlockAndIsolatesErrors() {
        UUID instanceId = UUID.randomUUID();
        UUID siteA = UUID.randomUUID();
        DashboardDataProvider provider = mock(DashboardDataProvider.class);
        when(provider.sourceType()).thenReturn("object");
        when(provider.listSources(instanceId)).thenReturn(List.of(new DashboardDataProvider.SourceInfo("pedido", "Pedidos", true,
            List.of(new DashboardDataProvider.SourceField("estado", "Estado", "select", List.of()),
                    new DashboardDataProvider.SourceField("total", "Total", "number", List.of())),
            "cliente", Map.of("en_preparacion", "En preparación"))));
        when(provider.aggregate(eq(instanceId), any(), any())).thenAnswer(inv -> {
            DashboardDataProvider.AggregateQuery q = inv.getArgument(2);
            if ("_site".equals(q.groupBy())) {
                return List.of(new DashboardDataProvider.Bucket(siteA.toString(), new BigDecimal("150000")),
                               new DashboardDataProvider.Bucket(null, new BigDecimal("50000")));
            }
            if ("estado".equals(q.groupBy())) {
                return List.of(new DashboardDataProvider.Bucket("en_preparacion", BigDecimal.valueOf(3)),
                               new DashboardDataProvider.Bucket("recibido", BigDecimal.ONE));
            }
            return List.of(new DashboardDataProvider.Bucket(null, BigDecimal.valueOf(1234)));
        });
        ObjectProvider<DashboardDataProvider> providers = mock(ObjectProvider.class);
        when(providers.orderedStream()).thenAnswer(inv -> Stream.of(provider));
        DashboardService service = new DashboardService(mock(DashboardRepository.class), providers, mock(PlatformAPI.class));

        Dashboard d = new Dashboard();
        d.setInstanceId(instanceId);
        d.setCode("t");
        d.setBlocks(List.of(
            Map.of("title", "Total", "source", "object:pedido", "display", "number"),
            Map.of("title", "Ventas", "source", "object:pedido", "metric", "sum", "field", "total", "groupBy", "_site", "display", "bars", "money", true),
            Map.of("title", "Estados", "source", "object:pedido", "groupBy", "estado", "display", "funnel"),
            Map.of("title", "Roto", "source", "object:no_existe", "display", "number")));

        List<DashboardService.BlockView> views = service.render(d, null, Map.of(siteA.toString(), "KIOSCO"),
            LocalDate.of(2026, 12, 15), "America/Bogota");

        assertThat(views).hasSize(4);
        assertThat(views.get(0).total()).isEqualTo("1.234");
        assertThat(views.get(1).items()).extracting(DashboardService.Item::label).containsExactly("KIOSCO", "Sin dato");
        assertThat(views.get(1).items().get(0).text()).isEqualTo("$ 150.000");
        assertThat(views.get(1).items().get(1).share()).isEqualTo(33);
        assertThat(views.get(2).items()).extracting(DashboardService.Item::label).containsExactly("En preparación", "Recibido");
        assertThat(views.get(2).items().get(0).share()).isEqualTo(75);
        assertThat(views.get(3).error()).contains("ya no existe");
    }

    @Test
    void dateColumnsAreContinuous() {
        List<DashboardDataProvider.Bucket> in = List.of(
            new DashboardDataProvider.Bucket("2026-12-14", BigDecimal.valueOf(3)),
            new DashboardDataProvider.Bucket("2026-12-11", BigDecimal.ONE));
        List<DashboardDataProvider.Bucket> days = DashboardService.fillDates(in, "day", LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 15));
        assertThat(days).extracting(DashboardDataProvider.Bucket::key)
            .containsExactly("2026-12-10", "2026-12-11", "2026-12-12", "2026-12-13", "2026-12-14", "2026-12-15");
        assertThat(days.get(4).value()).isEqualByComparingTo("3");
        assertThat(days.get(2).value()).isEqualByComparingTo("0");
        assertThat(DashboardService.fillDates(in, "day", null, null)).hasSize(4);
        // DATE_TRUNC('week') devuelve lunes: 2026-12-14 es lunes.
        assertThat(DashboardService.fillDates(List.of(new DashboardDataProvider.Bucket("2026-12-14", BigDecimal.ONE)), "week",
            LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 15))).extracting(DashboardDataProvider.Bucket::key)
            .containsExactly("2026-11-30", "2026-12-07", "2026-12-14");
        assertThat(DashboardService.fillDates(List.of(), "day", null, null)).isEmpty();
    }
}
