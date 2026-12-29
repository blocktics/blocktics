package io.blocktics.apps.workflows.dashboard;

import io.blocktics.apps.workflows.domain.InstanceStatus;
import io.blocktics.platform.api.DashboardDataProvider;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.ZoneId;
import java.util.*;

/**
 * Fuentes {@code workflow:<slug>} de los tableros: las ejecuciones de cada flujo (iniciadas, completadas…).
 * El sitio de una ejecución es el que la abrió ({@code _site_id} del contexto).
 */
@Component
public class WorkflowDashboardDataProvider implements DashboardDataProvider {

    private static final Map<String, String> STATUS_LABELS = Map.of(
        "IN_PROGRESS", "En curso",
        "SUBMITTED", "Enviado",
        "PENDING_REVIEW", "En revisión",
        "APPROVED", "Aprobado",
        "REJECTED", "Rechazado",
        "AMENDMENT", "Por corregir",
        "COMPLETED", "Completado",
        "CANCELLED", "Cancelado");

    /** Campos que se pueden usar y su expresión SQL. */
    private static final Map<String, String> COLUMNS = Map.of(
        "status", "i.status",
        "current_step_key", "i.current_step_key",
        "created_at", "i.created_at",
        "updated_at", "i.updated_at");

    private static final String SITE_EXPR = "(CAST(i.context_data AS jsonb) ->> '_site_id')";

    private final NamedParameterJdbcTemplate jdbc;

    public WorkflowDashboardDataProvider(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String sourceType() {
        return "workflow";
    }

    @Override
    public List<SourceInfo> listSources(UUID instanceId) {
        List<String> statuses = Arrays.stream(InstanceStatus.values()).map(Enum::name).toList();
        List<SourceField> fields = List.of(
            new SourceField("status", "Estado de la ejecución", "select", statuses),
            new SourceField("current_step_key", "Paso actual", "text", List.of()),
            new SourceField("created_at", "Fecha de inicio", "date", List.of()),
            new SourceField("updated_at", "Última actividad", "date", List.of()));
        List<SourceInfo> out = new ArrayList<>();
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT slug, name FROM wf_definitions WHERE instance_id = :i ORDER BY name",
                Map.of("i", instanceId))) {
            out.add(new SourceInfo(String.valueOf(row.get("slug")), String.valueOf(row.get("name")), true, fields,
                null, STATUS_LABELS));
        }
        return out;
    }

    @Override
    public List<Bucket> aggregate(UUID instanceId, UUID siteId, AggregateQuery q) {
        if (q.metric() != null && !"count".equals(q.metric())) {
            throw new IllegalArgumentException("En los flujos solo se pueden contar ejecuciones.");
        }
        MapSqlParameterSource p = new MapSqlParameterSource();
        p.addValue("i", instanceId);
        p.addValue("slug", q.sourceCode());
        p.addValue("tz", zone(q.zone()));
        StringBuilder where = new StringBuilder(
            "FROM wf_instances i JOIN wf_definitions d ON d.id = i.workflow_id WHERE i.instance_id = :i AND d.slug = :slug");
        if (siteId != null) {
            where.append(" AND ").append(SITE_EXPR).append(" = :site");
            p.addValue("site", siteId.toString());
        }
        int n = 0;
        for (Filter f : q.filters()) {
            String col = column(f.field());
            String v = f.value() == null ? "" : f.value().trim();
            boolean neg = v.startsWith("!");
            if (neg) v = v.substring(1).trim();
            String param = "f" + n++;
            p.addValue(param, v);
            String cmp = "LOWER(CAST(" + col + " AS TEXT)) = LOWER(:" + param + ")";
            where.append(neg ? " AND NOT (" + cmp + ")" : " AND " + cmp);
        }
        if (q.dateField() != null && (q.from() != null || q.to() != null)) {
            String d = date(q.dateField());
            if (q.from() != null) {
                where.append(" AND ").append(d).append(" >= :from");
                p.addValue("from", Date.valueOf(q.from()));
            }
            if (q.to() != null) {
                where.append(" AND ").append(d).append(" <= :to");
                p.addValue("to", Date.valueOf(q.to()));
            }
        }
        String g = q.groupBy();
        if (g == null || g.isBlank()) {
            Long count = jdbc.queryForObject("SELECT COUNT(*) " + where, p, Long.class);
            return List.of(new Bucket(null, BigDecimal.valueOf(count != null ? count : 0)));
        }
        String key;
        String order = "v DESC, k ASC";
        if (g.startsWith(GROUP_DATE_PREFIX)) {
            String unit = g.substring(GROUP_DATE_PREFIX.length());
            if (!List.of("day", "week", "month").contains(unit)) throw new IllegalArgumentException("Agrupación por fecha no válida.");
            key = "TO_CHAR(DATE_TRUNC('" + unit + "', " + date(q.dateField() != null ? q.dateField() : "created_at") + "), 'YYYY-MM-DD')";
            order = "k ASC";
        } else if (GROUP_SITE.equals(g)) {
            key = SITE_EXPR;
        } else {
            key = "CAST(" + column(g) + " AS TEXT)";
        }
        p.addValue("lim", q.limit());
        List<Bucket> out = new ArrayList<>();
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT " + key + " AS k, COUNT(*) AS v " + where + " GROUP BY 1 ORDER BY " + order + " LIMIT :lim", p)) {
            Object v = row.get("v");
            out.add(new Bucket(row.get("k") != null ? row.get("k").toString() : null,
                v instanceof Number num ? new BigDecimal(num.toString()) : BigDecimal.ZERO));
        }
        return out;
    }

    private static String column(String field) {
        String col = field != null ? COLUMNS.get(field) : null;
        if (col == null) throw new IllegalArgumentException("Campo no válido: «" + field + "».");
        return col;
    }

    private static String date(String field) {
        if (!"created_at".equals(field) && !"updated_at".equals(field)) {
            throw new IllegalArgumentException("El campo de fecha no es una fecha.");
        }
        return "(" + COLUMNS.get(field) + " AT TIME ZONE :tz)::date";
    }

    private static String zone(String z) {
        try {
            return ZoneId.of(z == null || z.isBlank() ? "America/Bogota" : z).getId();
        } catch (Exception e) {
            return "America/Bogota";
        }
    }
}
