package io.blocktics.objects.dashboard;

import io.blocktics.platform.api.DashboardDataProvider;
import io.blocktics.platform.api.DashboardDataProvider.SourceField;
import io.blocktics.platform.api.DashboardDataProvider.SourceInfo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Un bloque de tablero, tal como se guarda en {@code dashboards.blocks}:
 *
 * <pre>
 * {
 *   "title": "Pedidos por estado",
 *   "source": "object:pedido",            // o "workflow:hacer-pedido"
 *   "metric": "count",                    // count | sum | avg
 *   "field": "total_estimado",            // para sum y avg
 *   "groupBy": "estado",                  // campo, "_site" o "_date:day|week|month"
 *   "dateField": "fecha_entrega", "range": "semana",
 *   "filters": [{"field": "estado", "value": "!cancelado"}],
 *   "display": "bars",                    // number | bars | columns | line | split | funnel | table | records
 *   "limit": 10, "width": 1, "money": true,
 *   "compare": true                       // number: comparar con el periodo anterior
 * }
 * </pre>
 */
public record DashboardBlock(String title, String source, String metric, String field, String groupBy,
                             String dateField, String range, List<DashboardDataProvider.Filter> filters,
                             String display, int limit, int width, boolean money, boolean compare) {

    public static final List<String> METRICS = List.of("count", "sum", "avg");
    public static final List<String> DISPLAYS = List.of("number", "bars", "columns", "line", "split", "funnel", "table", "records");
    public static final List<String> DATE_GROUPS = List.of("day", "week", "month");
    private static final Set<String> GROUPABLE = Set.of("select", "text", "boolean", "phone", "email");

    public String sourceType() {
        int i = source.indexOf(':');
        return i > 0 ? source.substring(0, i) : "";
    }

    public String sourceCode() {
        int i = source.indexOf(':');
        return i > 0 ? source.substring(i + 1) : source;
    }

    public boolean groupsByDate() {
        return groupBy != null && groupBy.startsWith(DashboardDataProvider.GROUP_DATE_PREFIX);
    }

    /** Lee un bloque guardado (tolerante: valores desconocidos toman el valor por defecto). */
    public static DashboardBlock of(Map<String, Object> raw) {
        Map<String, Object> r = raw != null ? raw : Map.of();
        String metric = str(r.get("metric")).toLowerCase(Locale.ROOT);
        String display = str(r.get("display")).toLowerCase(Locale.ROOT);
        List<DashboardDataProvider.Filter> filters = new ArrayList<>();
        if (r.get("filters") instanceof List<?> l) {
            for (Object o : l) {
                if (o instanceof Map<?, ?> m) {
                    String f = str(m.get("field"));
                    String v = str(m.get("value"));
                    if (!f.isEmpty() && !v.isEmpty()) filters.add(new DashboardDataProvider.Filter(f, v));
                }
            }
        }
        return new DashboardBlock(
            str(r.get("title")),
            str(r.get("source")),
            METRICS.contains(metric) ? metric : "count",
            str(r.get("field")),
            str(r.get("groupBy")),
            str(r.get("dateField")),
            DashboardDates.PRESETS.contains(str(r.get("range"))) ? str(r.get("range")) : "",
            filters,
            DISPLAYS.contains(display) ? display : "number",
            intVal(r.get("limit"), 10, 1, 100),
            intVal(r.get("width"), 1, 1, 3),
            Boolean.TRUE.equals(r.get("money")) || "true".equalsIgnoreCase(str(r.get("money"))),
            Boolean.TRUE.equals(r.get("compare")) || "true".equalsIgnoreCase(str(r.get("compare"))));
    }

    /**
     * Valida el bloque contra su fuente y lo devuelve normalizado.
     *
     * @throws IllegalArgumentException con un mensaje para el usuario
     */
    public static Map<String, Object> validate(Map<String, Object> raw, SourceInfo source) {
        DashboardBlock b = of(raw);
        if (b.title().isEmpty()) throw new IllegalArgumentException("Ponle un título al bloque.");
        if (source == null) throw new IllegalArgumentException("Elige de dónde salen los datos.");
        if (!"count".equals(b.metric())) {
            SourceField f = source.field(b.field());
            if (f == null || !"number".equals(f.type())) {
                throw new IllegalArgumentException("Para sumar o promediar elige un campo numérico.");
            }
        }
        if (!b.groupBy().isEmpty()) {
            if (b.groupsByDate()) {
                String unit = b.groupBy().substring(DashboardDataProvider.GROUP_DATE_PREFIX.length());
                if (!DATE_GROUPS.contains(unit)) throw new IllegalArgumentException("Agrupación por fecha no válida.");
                if (b.dateField().isEmpty()) throw new IllegalArgumentException("Para agrupar por fecha elige el campo de fecha.");
            } else if (DashboardDataProvider.GROUP_SITE.equals(b.groupBy())) {
                if (!source.siteScoped()) throw new IllegalArgumentException("«" + source.name() + "» no tiene registros por sitio.");
            } else {
                SourceField f = source.field(b.groupBy());
                if (f == null || !GROUPABLE.contains(f.type())) {
                    throw new IllegalArgumentException("No se puede agrupar por «" + b.groupBy() + "».");
                }
            }
        }
        if (!b.dateField().isEmpty()) {
            SourceField f = source.field(b.dateField());
            if (f == null || !"date".equals(f.type())) throw new IllegalArgumentException("El campo de fecha no es una fecha.");
        }
        if (!b.range().isEmpty() && b.dateField().isEmpty()) {
            throw new IllegalArgumentException("Para filtrar por periodo elige el campo de fecha.");
        }
        for (DashboardDataProvider.Filter f : b.filters()) {
            if (source.field(f.field()) == null) throw new IllegalArgumentException("Filtro: el campo «" + f.field() + "» no existe.");
        }
        if ("records".equals(b.display()) && !"object".equals(b.sourceType())) {
            throw new IllegalArgumentException("La lista de registros solo está disponible para objetos.");
        }
        if (List.of("bars", "columns", "line", "split", "funnel", "table").contains(b.display()) && b.groupBy().isEmpty()) {
            throw new IllegalArgumentException("Las gráficas y tablas necesitan «Agrupar por».");
        }
        if ("line".equals(b.display()) && !b.groupsByDate()) {
            throw new IllegalArgumentException("La línea muestra una evolución: agrupa por día, semana o mes.");
        }
        if ("split".equals(b.display()) && b.groupsByDate()) {
            throw new IllegalArgumentException("La barra de proporciones reparte un total entre grupos: no agrupes por fecha.");
        }
        if ("split".equals(b.display()) && "avg".equals(b.metric())) {
            throw new IllegalArgumentException("Un promedio no se reparte: usa contar o sumar.");
        }
        if (b.compare() && (!"number".equals(b.display()) || DashboardDates.previous(b.range(), java.time.LocalDate.now()) == null)) {
            throw new IllegalArgumentException("La comparación es para cifras con un periodo pasado (hoy, últimos días, este mes…).");
        }
        return b.toMap();
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("title", title);
        m.put("source", source);
        m.put("metric", metric);
        if (!"count".equals(metric)) m.put("field", field);
        if (!groupBy.isEmpty()) m.put("groupBy", groupBy);
        if (!dateField.isEmpty()) m.put("dateField", dateField);
        if (!range.isEmpty()) m.put("range", range);
        if (!filters.isEmpty()) {
            List<Map<String, Object>> fs = new ArrayList<>();
            for (DashboardDataProvider.Filter f : filters) fs.add(Map.of("field", f.field(), "value", f.value()));
            m.put("filters", fs);
        }
        m.put("display", display);
        m.put("limit", limit);
        m.put("width", width);
        if (money) m.put("money", true);
        if (compare) m.put("compare", true);
        return m;
    }

    private static String str(Object o) {
        return o == null ? "" : o.toString().trim();
    }

    private static int intVal(Object o, int def, int min, int max) {
        try {
            int v = o instanceof Number n ? n.intValue() : Integer.parseInt(str(o));
            return Math.max(min, Math.min(max, v));
        } catch (Exception e) {
            return def;
        }
    }
}
