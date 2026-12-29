package io.blocktics.objects.view;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;

class AdminViewTest {

    private static final List<Map<String, Object>> FIELDS = List.of(
        Map.of("name", "nombre", "label", "Nombre", "type", "text"),
        Map.of("name", "imagen", "label", "Foto", "type", "image"),
        Map.of("name", "estado", "label", "Estado", "type", "select", "options", List.of("recibido", "en_preparacion")),
        Map.of("name", "fecha_entrega", "label", "Fecha de entrega", "type", "date"),
        Map.of("name", "total", "label", "Total", "type", "number"),
        Map.of("name", "activo", "label", "Activo", "type", "boolean"),
        Map.of("name", "telefono", "label", "Teléfono", "type", "phone"),
        Map.of("name", "items", "label", "Productos", "type", "repeatable")
    );

    @Test
    void validateNormalizesAKnownView() {
        Map<String, Object> raw = new HashMap<>();
        raw.put("list", "BOARD");
        raw.put("title", "nombre");
        raw.put("groupBy", "estado");
        raw.put("date", "fecha_entrega");
        raw.put("toggles", List.of("activo", "activo"));
        raw.put("money", "total");
        raw.put("sections", AdminView.parseSectionsText("Estado: estado\n\nCliente: nombre, telefono"));
        raw.put("labels", AdminView.parseLabelsText("en_preparacion = En preparación\nbasura"));
        raw.put("unknown", "x");

        Map<String, Object> saved = AdminView.validate(raw, FIELDS);

        assertThat(saved).containsEntry("list", "board").containsEntry("groupBy", "estado")
            .containsEntry("toggles", List.of("activo")).containsEntry("money", List.of("total"))
            .doesNotContainKey("unknown");
        assertThat(saved.get("labels")).isEqualTo(Map.of("en_preparacion", "En preparación"));
        assertThat(AdminView.of(saved).sectionsText()).isEqualTo("Estado: estado\nCliente: nombre, telefono");
    }

    @Test
    void validateRejectsWrongFieldsAndTypes() {
        assertThatThrownBy(() -> AdminView.validate(Map.of("title", "no_existe"), FIELDS))
            .hasMessageContaining("no existe");
        assertThatThrownBy(() -> AdminView.validate(Map.of("groupBy", "nombre"), FIELDS))
            .hasMessageContaining("select");
        assertThatThrownBy(() -> AdminView.validate(Map.of("toggles", List.of("nombre")), FIELDS))
            .hasMessageContaining("boolean");
        assertThatThrownBy(() -> AdminView.validate(Map.of("list", "board"), FIELDS))
            .hasMessageContaining("Agrupar por");
        assertThatThrownBy(() -> AdminView.validate(Map.of("sections",
                List.of(Map.of("title", "A", "fields", List.of("nombre")), Map.of("title", "B", "fields", List.of("nombre")))), FIELDS))
            .hasMessageContaining("más de una sección");
    }

    @Test
    void unknownOrEmptyViewIsATable() {
        AdminView v = AdminView.of(Map.of("list", "kanban"));
        assertThat(v.isTable()).isTrue();
        assertThat(AdminView.of(Map.of("list", "board")).isBoard()).as("tablero sin agrupar = tabla").isFalse();
        assertThat(AdminView.of(null).toMap()).containsEntry("list", "table");
    }

    @Test
    void sectionsKeepConfiguredOrderAndPutTheRestAtTheEnd() {
        AdminView v = AdminView.of(Map.of("sections", List.of(Map.of("title", "Estado", "fields", List.of("estado", "no_existe")))), FIELDS);
        List<AdminView.Section> sections = v.resolveSections(FIELDS);
        assertThat(sections).extracting(AdminView.Section::title).containsExactly("Estado", "Otros datos");
        assertThat(sections.get(0).fields()).hasSize(1);
        assertThat(sections.get(1).fields()).hasSize(FIELDS.size() - 1);
        assertThat(AdminView.of(Map.of()).resolveSections(FIELDS)).singleElement()
            .satisfies(s -> assertThat(s.title()).isEmpty());
    }

    @Test
    void textFormatsMoneyOptionsBooleansAndDates() {
        AdminView v = AdminView.of(Map.of("money", List.of("total"), "labels", Map.of("recibido", "Nuevo")), FIELDS);
        Map<String, Object> row = new HashMap<>();
        row.put("total", new java.math.BigDecimal("185000"));
        row.put("estado", "en_preparacion");
        row.put("activo", true);
        row.put("fecha_entrega", java.sql.Date.valueOf("2026-12-20"));
        assertThat(v.text(row, "total")).isEqualTo("$ 185.000");
        assertThat(v.text(row, "estado")).isEqualTo("En preparacion");
        assertThat(v.label("recibido")).isEqualTo("Nuevo");
        assertThat(v.text(row, "activo")).isEqualTo("Sí");
        assertThat(v.text(row, "fecha_entrega")).contains("20").contains("2026");
        assertThat(v.text(row, "nombre")).isEmpty();
    }

    @Test
    void whatsappAddsCountryCodeToLocalNumbers() {
        AdminView v = AdminView.of(Map.of("phone", "telefono", "phoneCountryCode", "+57"), FIELDS);
        assertThat(v.whatsappUrl(Map.of("telefono", "300 123 4567"))).isEqualTo("https://wa.me/573001234567");
        assertThat(v.whatsappUrl(Map.of("telefono", "+57 300 123 4567"))).isEqualTo("https://wa.me/573001234567");
        assertThat(v.whatsappUrl(Map.of("telefono", "123"))).isEmpty();
        assertThat(AdminView.of(Map.of()).whatsappUrl(Map.of("telefono", "3001234567"))).isEmpty();
    }

    @Test
    void quickEditOnlyForTogglesAndGroupBy() {
        AdminView v = AdminView.of(Map.of("toggles", List.of("activo"), "groupBy", "estado"));
        assertThat(v.isQuickEditable("activo")).isTrue();
        assertThat(v.isQuickEditable("estado")).isTrue();
        assertThat(v.isQuickEditable("total")).isFalse();
        assertThat(v.isQuickEditable(null)).isFalse();
    }

    @Test
    void dateRangesAreRelativeToToday() {
        LocalDate today = LocalDate.of(2026, 12, 14);
        assertThat(AdminView.dateRange("hoy", today)).containsExactly(today, today);
        assertThat(AdminView.dateRange("manana", today)).containsExactly(today.plusDays(1), today.plusDays(1));
        assertThat(AdminView.dateRange("semana", today)).containsExactly(today, today.plusDays(6));
        assertThat(AdminView.dateRange("pasados", today)).containsExactly(null, today.minusDays(1));
        assertThat(AdminView.dateRange("otra", today)).isNull();
    }

    @Test
    void togglesAndNumbersForForms() {
        AdminView v = AdminView.of(Map.of());
        assertThat(v.isOn(Map.of("activo", true), "activo")).isTrue();
        assertThat(v.isOn(Map.of("activo", "t"), "activo")).isTrue();
        assertThat(v.isOn(Map.of("activo", false), "activo")).isFalse();
        assertThat(v.isOn(Map.of(), "activo")).isFalse();
        assertThat(v.plainNumber(new java.math.BigDecimal("101.0000"))).isEqualTo("101");
        assertThat(v.plainNumber(new java.math.BigDecimal("4800.50"))).isEqualTo("4800.5");
        assertThat(v.plainNumber(null)).isEmpty();
    }
}
