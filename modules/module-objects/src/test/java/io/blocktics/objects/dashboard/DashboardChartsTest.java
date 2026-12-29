package io.blocktics.objects.dashboard;

import io.blocktics.objects.domain.ObjectDefinition;
import io.blocktics.platform.api.DashboardDataProvider;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Fase 3 de los tableros: rangos nuevos, comparación, línea, proporciones y campos de listas. */
class DashboardChartsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 16);

    @Test
    void newRangesAndPreviousPeriods() {
        assertThat(DashboardDates.range("ultimos90", TODAY)).containsExactly(LocalDate.of(2026, 9, 18), TODAY);
        assertThat(DashboardDates.range("mes_anterior", TODAY)).containsExactly(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30));
        assertThat(DashboardDates.previous("hoy", TODAY)).containsExactly(TODAY.minusDays(1), TODAY.minusDays(1));
        assertThat(DashboardDates.previous("ultimos7", TODAY)).containsExactly(LocalDate.of(2026, 12, 3), LocalDate.of(2026, 12, 9));
        assertThat(DashboardDates.previous("este_mes", TODAY)).containsExactly(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30));
        assertThat(DashboardDates.previous("mes_anterior", TODAY)).containsExactly(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31));
        assertThat(DashboardDates.previous("este_anio", TODAY)).containsExactly(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31));
        assertThat(DashboardDates.previous("proximos7", TODAY)).isNull();
        assertThat(DashboardDates.previous("desde_hoy", TODAY)).isNull();
    }

    private static final DashboardDataProvider.SourceInfo PEDIDO = new DashboardDataProvider.SourceInfo("pedido", "Pedidos", true,
        List.of(new DashboardDataProvider.SourceField("estado", "Estado", "select", List.of("recibido")),
                new DashboardDataProvider.SourceField("fecha_entrega", "Entrega", "date", List.of()),
                new DashboardDataProvider.SourceField("total_estimado", "Total", "number", List.of()),
                new DashboardDataProvider.SourceField("items.nombre", "Productos › Producto", "text", List.of()),
                new DashboardDataProvider.SourceField("items.cantidad", "Productos › Cantidad", "number", List.of())),
        null, Map.of());

    @Test
    void validatesLineSplitAndCompare() {
        assertThatThrownBy(() -> DashboardBlock.validate(Map.of("title", "T", "source", "object:pedido", "display", "line",
            "groupBy", "estado"), PEDIDO)).hasMessageContaining("agrupa por día");
        assertThat(DashboardBlock.validate(Map.of("title", "T", "source", "object:pedido", "display", "line",
            "groupBy", "_date:week", "dateField", "fecha_entrega"), PEDIDO)).containsEntry("display", "line");
        assertThatThrownBy(() -> DashboardBlock.validate(Map.of("title", "T", "source", "object:pedido", "display", "split",
            "groupBy", "_date:day", "dateField", "fecha_entrega"), PEDIDO)).hasMessageContaining("no agrupes por fecha");
        assertThat(DashboardBlock.validate(Map.of("title", "Top", "source", "object:pedido", "display", "bars",
            "metric", "sum", "field", "items.cantidad", "groupBy", "items.nombre"), PEDIDO)).containsEntry("groupBy", "items.nombre");
        assertThat(DashboardBlock.validate(Map.of("title", "T", "source", "object:pedido", "display", "number",
            "dateField", "fecha_entrega", "range", "este_mes", "compare", true), PEDIDO)).containsEntry("compare", true);
        assertThatThrownBy(() -> DashboardBlock.validate(Map.of("title", "T", "source", "object:pedido", "display", "number",
            "dateField", "fecha_entrega", "range", "proximos7", "compare", true), PEDIDO)).hasMessageContaining("comparación");
    }

    private static DashboardBlock number(String range) {
        return DashboardBlock.of(Map.of("title", "T", "source", "object:pedido", "display", "number", "range", range));
    }

    @Test
    void comparisonTextAndDirection() {
        var up = DashboardService.compare(new BigDecimal("12"), new BigDecimal("8"), number("este_mes"));
        assertThat(up.text()).isEqualTo("+50 %");
        assertThat(up.direction()).isEqualTo(1);
        assertThat(up.against()).isEqualTo("al mes anterior");
        assertThat(up.previous()).isEqualTo("8");
        var down = DashboardService.compare(new BigDecimal("3"), new BigDecimal("4"), number("hoy"));
        assertThat(down.text()).isEqualTo("−25 %");
        assertThat(down.direction()).isEqualTo(-1);
        assertThat(DashboardService.compare(BigDecimal.ONE, BigDecimal.ZERO, number("hoy")).text()).isEqualTo("Nuevo");
        assertThat(DashboardService.compare(BigDecimal.ZERO, BigDecimal.ZERO, number("hoy")).text()).isEqualTo("Sin cambio");
    }

    @Test
    void lineIsDrawnFromZeroAcrossTheCanvas() {
        List<DashboardService.Item> items = List.of(
            new DashboardService.Item("lun", BigDecimal.ZERO, "0", 0),
            new DashboardService.Item("mar", new BigDecimal("4"), "4", 100),
            new DashboardService.Item("mié", new BigDecimal("2"), "2", 50));
        var line = DashboardService.line(items, new BigDecimal("4"), number("ultimos7"));
        assertThat(line.points()).hasSize(3);
        assertThat(line.points().get(0).x()).isEqualTo(6.0);
        assertThat(line.points().get(0).y()).isEqualTo(114.0);   // cero en la base
        assertThat(line.points().get(1).y()).isEqualTo(6.0);     // máximo arriba
        assertThat(line.points().get(2).x()).isEqualTo(294.0);
        assertThat(line.path()).startsWith("M6.0 114.0 L150.0 6.0");
        assertThat(line.area()).endsWith("Z");
        assertThat(line.max()).isEqualTo("4");
    }

    @Test
    void listSubfieldsArePublishedAndSafelyQuoted() {
        ObjectDefinition def = new ObjectDefinition();
        def.setCode("pedido");
        def.setName("Pedido");
        def.setFields(List.of(
            Map.of("name", "estado", "type", "select"),
            Map.of("name", "items", "label", "Productos", "type", "repeatable", "fields", List.of(
                Map.of("name", "nombre", "label", "Producto", "type", "text"),
                Map.of("name", "cantidad", "label", "Cantidad", "type", "number"),
                Map.of("name", "foto", "type", "image")))));
        var info = ObjectDashboardDataProvider.info(def);
        assertThat(info.field("items.nombre").label()).isEqualTo("Productos › Producto");
        assertThat(info.field("items.cantidad").type()).isEqualTo("number");
        assertThat(info.field("items.foto")).isNull();

        assertThat(ObjectDashboardDataProvider.itemExpr("items.nombre", "text")).isEqualTo("bt_item ->> 'nombre'");
        assertThat(ObjectDashboardDataProvider.itemExpr("items.cantidad", "number"))
            .isEqualTo("CAST(NULLIF(TRIM(bt_item ->> 'cantidad'), '') AS NUMERIC)");
        assertThatThrownBy(() -> ObjectDashboardDataProvider.itemExpr("items.x'; drop", "text"))
            .isInstanceOf(IllegalArgumentException.class);

        var q = new DashboardDataProvider.AggregateQuery("pedido", "count", null, "items.nombre",
            List.of(new DashboardDataProvider.Filter("items.marca", "@sitio"), new DashboardDataProvider.Filter("estado", "!cancelado")),
            null, null, null, 10, null);
        assertThat(ObjectDashboardDataProvider.withoutSitePlaceholder(q).filters())
            .extracting(DashboardDataProvider.Filter::field).containsExactly("estado");
    }
}
