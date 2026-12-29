package io.blocktics.objects.dashboard;

import io.blocktics.platform.api.DashboardDataProvider.SourceField;
import io.blocktics.platform.api.DashboardDataProvider.SourceInfo;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;

class DashboardBlockTest {

    private static final SourceInfo PEDIDO = new SourceInfo("pedido", "Pedidos", true, List.of(
        new SourceField("estado", "Estado", "select", List.of("recibido", "entregado")),
        new SourceField("total", "Total", "number", List.of()),
        new SourceField("fecha_entrega", "Fecha", "date", List.of()),
        new SourceField("items", "Productos", "repeatable", List.of())), "cliente", Map.of());

    private static Map<String, Object> block(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        m.put("title", "Bloque");
        m.put("source", "object:pedido");
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    @Test
    void validBlockIsNormalized() {
        Map<String, Object> saved = DashboardBlock.validate(block("metric", "SUM", "field", "total", "groupBy", "_site",
            "display", "bars", "width", "9", "money", "true",
            "filters", List.of(Map.of("field", "estado", "value", "!cancelado"), Map.of("field", "", "value", "x"))), PEDIDO);
        assertThat(saved).containsEntry("metric", "sum").containsEntry("width", 3).containsEntry("money", true)
            .containsEntry("groupBy", "_site");
        assertThat((List<?>) saved.get("filters")).hasSize(1);
        DashboardBlock b = DashboardBlock.of(saved);
        assertThat(b.sourceType()).isEqualTo("object");
        assertThat(b.sourceCode()).isEqualTo("pedido");
    }

    @Test
    void invalidBlocksExplainWhy() {
        assertThatThrownBy(() -> DashboardBlock.validate(block("title", ""), PEDIDO)).hasMessageContaining("título");
        assertThatThrownBy(() -> DashboardBlock.validate(block(), null)).hasMessageContaining("datos");
        assertThatThrownBy(() -> DashboardBlock.validate(block("metric", "sum", "field", "estado"), PEDIDO)).hasMessageContaining("numérico");
        assertThatThrownBy(() -> DashboardBlock.validate(block("display", "bars"), PEDIDO)).hasMessageContaining("Agrupar por");
        assertThatThrownBy(() -> DashboardBlock.validate(block("display", "bars", "groupBy", "items"), PEDIDO)).hasMessageContaining("agrupar");
        assertThatThrownBy(() -> DashboardBlock.validate(block("display", "columns", "groupBy", "_date:day"), PEDIDO)).hasMessageContaining("fecha");
        assertThatThrownBy(() -> DashboardBlock.validate(block("range", "hoy"), PEDIDO)).hasMessageContaining("fecha");
        assertThatThrownBy(() -> DashboardBlock.validate(block("filters", List.of(Map.of("field", "x", "value", "1"))), PEDIDO)).hasMessageContaining("no existe");
        SourceInfo noSites = new SourceInfo("p", "P", false, PEDIDO.fields(), null, Map.of());
        assertThatThrownBy(() -> DashboardBlock.validate(block("display", "bars", "groupBy", "_site"), noSites)).hasMessageContaining("sitio");
        assertThatThrownBy(() -> DashboardBlock.validate(block("source", "workflow:x", "display", "records"), PEDIDO)).hasMessageContaining("objetos");
    }

    @Test
    void periodsAreRelativeToToday() {
        LocalDate today = LocalDate.of(2026, 12, 15);
        assertThat(DashboardDates.range("hoy", today)).containsExactly(today, today);
        assertThat(DashboardDates.range("ultimos7", today)).containsExactly(LocalDate.of(2026, 12, 9), today);
        assertThat(DashboardDates.range("este_mes", today)).containsExactly(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31));
        assertThat(DashboardDates.range("desde_hoy", today)).containsExactly(today, null);
        assertThat(DashboardDates.range("", today)).isNull();
        assertThat(DashboardService.slug("Pedidos de Hoy — Ñandú")).isEqualTo("pedidos-de-hoy-nandu");
    }
}
