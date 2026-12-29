package io.blocktics.apps.cms.visits;

import io.blocktics.platform.api.DashboardDataProvider;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Date;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Fuente {@code visits:paginas} de los tableros (ADR-0058): el resumen diario de visitas a las páginas públicas.
 * Contar ({@code count}) suma vistas; {@code sum} acepta {@code views} o {@code visitors}.
 */
@Component
public class VisitDashboardDataProvider implements DashboardDataProvider {

    static final String SOURCE = "paginas";

    private static final Map<String, String> COLUMNS = Map.of(
        "day", "v.day",
        "page", "v.page",
        "source", "v.source",
        "device", "v.device",
        "views", "v.views",
        "visitors", "v.visitors");

    static final Map<String, String> FIXED_LABELS = Map.ofEntries(
        Map.entry(VisitClassifier.DIRECT, "Directo"),
        Map.entry(VisitClassifier.GOOGLE, "Google y buscadores"),
        Map.entry(VisitClassifier.WHATSAPP, "WhatsApp"),
        Map.entry(VisitClassifier.INSTAGRAM, "Instagram"),
        Map.entry(VisitClassifier.FACEBOOK, "Facebook"),
        Map.entry(VisitClassifier.TIKTOK, "TikTok"),
        Map.entry(VisitClassifier.INTERNAL, "Desde el mismo sitio"),
        Map.entry(VisitClassifier.OTHER, "Otros sitios"),
        Map.entry(VisitClassifier.MOBILE, "Móvil"),
        Map.entry(VisitClassifier.TABLET, "Tableta"),
        Map.entry(VisitClassifier.DESKTOP, "Computador"));

    private final NamedParameterJdbcTemplate jdbc;

    public VisitDashboardDataProvider(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String sourceType() {
        return "visits";
    }

    @Override
    public List<SourceInfo> listSources(UUID instanceId) {
        List<SourceField> fields = List.of(
            new SourceField("day", "Día", "date", List.of()),
            new SourceField("page", "Página", "text", List.of()),
            new SourceField("source", "Origen", "select", List.of(VisitClassifier.DIRECT, VisitClassifier.GOOGLE,
                VisitClassifier.WHATSAPP, VisitClassifier.INSTAGRAM, VisitClassifier.FACEBOOK, VisitClassifier.TIKTOK,
                VisitClassifier.INTERNAL, VisitClassifier.OTHER)),
            new SourceField("device", "Dispositivo", "select",
                List.of(VisitClassifier.MOBILE, VisitClassifier.TABLET, VisitClassifier.DESKTOP)),
            new SourceField("views", "Vistas", "number", List.of()),
            new SourceField("visitors", "Visitantes", "number", List.of()));
        // Las páginas se muestran con su título (el slug es la clave guardada).
        Map<String, String> labels = new LinkedHashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT DISTINCT ON (slug) slug, title FROM pages WHERE instance_id = :i AND title IS NOT NULL ORDER BY slug, title",
                Map.of("i", instanceId))) {
            Object slug = row.get("slug");
            Object title = row.get("title");
            if (slug != null && title != null && !FIXED_LABELS.containsKey(slug.toString())) {
                labels.put(slug.toString(), title.toString());
            }
        }
        labels.putAll(FIXED_LABELS);
        return List.of(new SourceInfo(SOURCE, "Visitas a las páginas", true, fields, null, labels));
    }

    @Override
    public List<Bucket> aggregate(UUID instanceId, UUID siteId, AggregateQuery q) {
        if (!SOURCE.equals(q.sourceCode())) throw new IllegalArgumentException("La fuente «" + q.sourceCode() + "» no existe.");
        String metric = metricExpr(q.metric(), q.metricField());
        MapSqlParameterSource p = new MapSqlParameterSource();
        p.addValue("i", instanceId);
        StringBuilder where = new StringBuilder("FROM site_visits_daily v WHERE v.instance_id = :i");
        if (siteId != null) {
            where.append(" AND v.site_id = :site");
            p.addValue("site", siteId);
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
        if (q.dateField() != null && !"day".equals(q.dateField())) {
            throw new IllegalArgumentException("El campo de fecha de las visitas es «day».");
        }
        if (q.from() != null) {
            where.append(" AND v.day >= :from");
            p.addValue("from", Date.valueOf(q.from()));
        }
        if (q.to() != null) {
            where.append(" AND v.day <= :to");
            p.addValue("to", Date.valueOf(q.to()));
        }
        String g = q.groupBy();
        if (g == null || g.isBlank()) {
            Number total = jdbc.queryForObject("SELECT COALESCE(" + metric + ", 0) " + where, p, Number.class);
            return List.of(new Bucket(null, total != null ? new BigDecimal(total.toString()) : BigDecimal.ZERO));
        }
        String key;
        String order = "v DESC, k ASC";
        if (g.startsWith(GROUP_DATE_PREFIX)) {
            String unit = g.substring(GROUP_DATE_PREFIX.length());
            if (!List.of("day", "week", "month").contains(unit)) throw new IllegalArgumentException("Agrupación por fecha no válida.");
            key = "TO_CHAR(DATE_TRUNC('" + unit + "', v.day), 'YYYY-MM-DD')";
            order = "k ASC";
        } else if (GROUP_SITE.equals(g)) {
            key = "CAST(v.site_id AS TEXT)";
        } else {
            key = "CAST(" + column(g) + " AS TEXT)";
        }
        p.addValue("lim", q.limit());
        List<Bucket> out = new ArrayList<>();
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT " + key + " AS k, " + metric + " AS v " + where + " GROUP BY 1 ORDER BY " + order + " LIMIT :lim", p)) {
            Object v = row.get("v");
            out.add(new Bucket(row.get("k") != null ? row.get("k").toString() : null,
                v instanceof Number num ? new BigDecimal(num.toString()) : BigDecimal.ZERO));
        }
        return out;
    }

    /** {@code count} suma vistas; {@code sum} suma vistas o visitantes; el promedio no tiene sentido sobre un resumen. */
    static String metricExpr(String metric, String field) {
        if (metric == null || metric.isBlank() || "count".equals(metric)) return "SUM(v.views)";
        if ("sum".equals(metric)) {
            if ("views".equals(field) || "visitors".equals(field)) return "SUM(v." + field + ")";
            throw new IllegalArgumentException("En las visitas se suman «views» (vistas) o «visitors» (visitantes).");
        }
        throw new IllegalArgumentException("En las visitas solo se cuentan o suman vistas y visitantes.");
    }

    private static String column(String field) {
        String col = field != null ? COLUMNS.get(field) : null;
        if (col == null || "views".equals(field) || "visitors".equals(field)) {
            throw new IllegalArgumentException("Campo no válido: «" + field + "».");
        }
        return col;
    }
}
