package io.blocktics.objects.dashboard;

import io.blocktics.platform.api.DashboardDataProvider;
import io.blocktics.platform.api.DashboardDataProvider.Bucket;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Construye la consulta de agregación de un bloque sobre una tabla. Las fuentes solo dicen cómo se escribe cada
 * campo en SQL ({@code columnFor}); los nombres llegan ya validados contra los campos declarados.
 */
public final class SqlAggregation {

    private SqlAggregation() {}

    /**
     * @param fromWhere  «FROM tabla WHERE …» con las condiciones base (instancia, sitio…) ya puestas en {@code params}
     * @param columnFor  expresión SQL de un campo declarado (o {@code null} si no existe)
     * @param dateExpr   expresión SQL de tipo fecha para un campo de fecha
     */
    public static List<Bucket> aggregate(NamedParameterJdbcTemplate jdbc, String fromWhere, MapSqlParameterSource params,
                                         DashboardDataProvider.AggregateQuery q,
                                         Function<String, String> columnFor, Function<String, String> dateExpr,
                                         String siteColumn) {
        StringBuilder where = new StringBuilder(fromWhere);
        appendFilters(where, params, q, columnFor, dateExpr);

        String metricExpr = switch (q.metric() == null ? "count" : q.metric()) {
            case "sum" -> "COALESCE(SUM(" + requireColumn(columnFor, q.metricField()) + "), 0)";
            case "avg" -> "AVG(" + requireColumn(columnFor, q.metricField()) + ")";
            default -> "COUNT(*)";
        };

        String group = q.groupBy();
        if (group == null || group.isBlank()) {
            Map<String, Object> row = jdbc.queryForMap("SELECT " + metricExpr + " AS v " + where, params);
            return List.of(new Bucket(null, toDecimal(row.get("v"))));
        }

        String keyExpr;
        String order;
        if (group.startsWith(DashboardDataProvider.GROUP_DATE_PREFIX)) {
            String unit = group.substring(DashboardDataProvider.GROUP_DATE_PREFIX.length());
            if (!List.of("day", "week", "month").contains(unit)) throw new IllegalArgumentException("Agrupación por fecha no válida.");
            String d = dateExpr.apply(q.dateField());
            if (d == null) throw new IllegalArgumentException("Falta el campo de fecha.");
            keyExpr = "TO_CHAR(DATE_TRUNC('" + unit + "', " + d + "), 'YYYY-MM-DD')";
            order = "k ASC";
        } else if (DashboardDataProvider.GROUP_SITE.equals(group)) {
            if (siteColumn == null) throw new IllegalArgumentException("Esta fuente no tiene registros por sitio.");
            keyExpr = "CAST(" + siteColumn + " AS TEXT)";
            order = "v DESC, k ASC";
        } else {
            keyExpr = "CAST(" + requireColumn(columnFor, group) + " AS TEXT)";
            order = "v DESC, k ASC";
        }
        params.addValue("lim", q.limit());
        String sql = "SELECT " + keyExpr + " AS k, " + metricExpr + " AS v " + where
            + " GROUP BY 1 ORDER BY " + order + " LIMIT :lim";
        List<Bucket> out = new ArrayList<>();
        for (Map<String, Object> row : jdbc.queryForList(sql, params)) {
            out.add(new Bucket(row.get("k") != null ? row.get("k").toString() : null, toDecimal(row.get("v"))));
        }
        return out;
    }

    /** Filtros de igualdad («!valor» = distinto) y rango de fechas. */
    public static void appendFilters(StringBuilder where, MapSqlParameterSource params, DashboardDataProvider.AggregateQuery q,
                                     Function<String, String> columnFor, Function<String, String> dateExpr) {
        int i = 0;
        for (DashboardDataProvider.Filter f : q.filters()) {
            String col = requireColumn(columnFor, f.field());
            String value = f.value() == null ? "" : f.value().trim();
            boolean negate = value.startsWith("!");
            if (negate) value = value.substring(1).trim();
            String p = "df" + i++;
            params.addValue(p, value);
            String cmp = "LOWER(TRIM(CAST(" + col + " AS TEXT))) = LOWER(:" + p + ")";
            where.append(negate ? " AND (" + col + " IS NULL OR NOT (" + cmp + "))" : " AND " + cmp);
        }
        if (q.dateField() != null && !q.dateField().isBlank() && (q.from() != null || q.to() != null)) {
            String d = dateExpr.apply(q.dateField());
            if (d == null) throw new IllegalArgumentException("El campo de fecha no es una fecha.");
            if (q.from() != null) {
                where.append(" AND ").append(d).append(" >= :dateFrom");
                params.addValue("dateFrom", Date.valueOf(q.from()));
            }
            if (q.to() != null) {
                where.append(" AND ").append(d).append(" <= :dateTo");
                params.addValue("dateTo", Date.valueOf(q.to()));
            }
        }
    }

    /** Zona horaria validada (por defecto America/Bogota). */
    public static String zone(String zone) {
        try {
            return ZoneId.of(zone == null || zone.isBlank() ? "America/Bogota" : zone).getId();
        } catch (Exception e) {
            return "America/Bogota";
        }
    }

    private static String requireColumn(Function<String, String> columnFor, String field) {
        String col = field != null ? columnFor.apply(field) : null;
        if (col == null) throw new IllegalArgumentException("Campo no válido: «" + field + "».");
        return col;
    }

    static BigDecimal toDecimal(Object v) {
        if (v == null) return BigDecimal.ZERO;
        if (v instanceof BigDecimal b) return b;
        if (v instanceof Number n) return new BigDecimal(n.toString());
        try {
            return new BigDecimal(v.toString());
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }
}
