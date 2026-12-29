package io.blocktics.apps.cms.dashboard;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Datos de los widgets del CMS en el inicio del panel: visitas de los últimos 30 días y últimas ediciones.
 * Quien llama entrega los sitios que el usuario puede ver; sin sitios no se consulta nada.
 */
@Service
public class CmsPanelService {

    public static final int DAYS = 30;
    static final int TOP_PAGES = 3;
    /** Misma zona con la que se guarda el resumen diario de visitas (ADR-0058). */
    private static final ZoneId ZONE = ZoneId.of("America/Bogota");
    private static final Locale ES = Locale.forLanguageTag("es-CO");
    private static final DateTimeFormatter DAY_MONTH = DateTimeFormatter.ofPattern("d MMM", ES);
    private static final DateTimeFormatter DAY_MONTH_YEAR = DateTimeFormatter.ofPattern("d MMM yyyy", ES);

    /** Una barra del gráfico; posición y alto en porcentaje del área de dibujo. */
    public record DayBar(String label, long views, String x, String width, String y, String height) {}

    public record TopPage(String title, long views) {}

    /** @param changePercent variación frente a los 30 días anteriores; nulo si no hay historia para comparar */
    public record VisitSummary(long views, long dailyVisitors, Integer changePercent, long peak,
                               List<DayBar> days, List<TopPage> topPages) {
        public boolean isEmpty() { return views == 0; }
        /** «▲ 12 %», «▼ 5 %» o «0 %». */
        public String changeLabel() {
            if (changePercent == null) return "";
            String arrow = changePercent > 0 ? "▲ " : changePercent < 0 ? "▼ " : "";
            return arrow + Math.abs(changePercent) + " %";
        }
        public String firstDay() { return days.getFirst().label(); }
    }

    public record RecentEdit(UUID id, boolean page, String title, String siteName, String statusLabel,
                             boolean published, String when) {}

    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;

    @Autowired
    public CmsPanelService(NamedParameterJdbcTemplate jdbc) {
        this(jdbc, Clock.system(ZONE));
    }

    CmsPanelService(NamedParameterJdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public VisitSummary visits(UUID instanceId, Collection<UUID> siteIds) {
        LocalDate today = LocalDate.now(clock);
        LocalDate from = today.minusDays(DAYS - 1L);
        if (siteIds.isEmpty()) {
            return new VisitSummary(0, 0, null, 0, bars(from, Map.of()), List.of());
        }
        LocalDate previousFrom = from.minusDays(DAYS);
        MapSqlParameterSource p = new MapSqlParameterSource()
            .addValue("instance", instanceId)
            .addValue("sites", siteIds)
            .addValue("from", Date.valueOf(from))
            .addValue("to", Date.valueOf(today))
            .addValue("prev", Date.valueOf(previousFrom));

        Map<LocalDate, Long> viewsByDay = new HashMap<>();
        long[] totals = new long[2];
        jdbc.query("""
            SELECT day, SUM(views) AS views, SUM(visitors) AS visitors FROM site_visits_daily
            WHERE instance_id = :instance AND site_id IN (:sites) AND day BETWEEN :from AND :to
            GROUP BY day""", p, rs -> {
                viewsByDay.put(rs.getDate("day").toLocalDate(), rs.getLong("views"));
                totals[0] += rs.getLong("views");
                totals[1] += rs.getLong("visitors");
            });

        // Solo se compara si el conteo ya existía al empezar el periodo anterior: si no, la subida sería engañosa.
        Integer change = jdbc.queryForObject("""
            SELECT COALESCE(SUM(views) FILTER (WHERE day >= :prev), 0) AS views, MIN(day) AS first_day
            FROM site_visits_daily WHERE instance_id = :instance AND site_id IN (:sites) AND day < :from""", p,
            (rs, n) -> {
                Date first = rs.getDate("first_day");
                boolean comparable = first != null && !first.toLocalDate().isAfter(previousFrom);
                return comparable ? changePercent(totals[0], rs.getLong("views")) : null;
            });

        List<TopPage> top = jdbc.query("""
            SELECT COALESCE(MAX(p.title), v.page) AS title, SUM(v.views) AS views
            FROM site_visits_daily v
            LEFT JOIN pages p ON p.site_id = v.site_id AND p.instance_id = v.instance_id AND p.slug = v.page
            WHERE v.instance_id = :instance AND v.site_id IN (:sites) AND v.day BETWEEN :from AND :to
            GROUP BY v.site_id, v.page ORDER BY views DESC, title LIMIT %d""".formatted(TOP_PAGES), p,
            (rs, n) -> new TopPage(rs.getString("title"), rs.getLong("views")));

        long peak = viewsByDay.values().stream().mapToLong(Long::longValue).max().orElse(0);
        return new VisitSummary(totals[0], Math.round(totals[1] / (double) DAYS), change, peak,
            bars(from, viewsByDay), top);
    }

    /**
     * Últimas páginas y contenidos modificados. Los contenidos globales (sin sitio) se incluyen junto a los del sitio,
     * igual que en la lista de contenidos.
     */
    public List<RecentEdit> recentEdits(UUID instanceId, Collection<UUID> pageSites, Collection<UUID> contentSites,
                                        boolean includeGlobalContent, int limit) {
        List<String> parts = new ArrayList<>();
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("instance", instanceId).addValue("lim", limit);
        if (!pageSites.isEmpty()) {
            p.addValue("pageSites", pageSites);
            parts.add("""
                SELECT id, TRUE AS is_page, title, site_id, status, updated_at FROM pages
                WHERE instance_id = :instance AND site_id IN (:pageSites) AND status <> 'ARCHIVED'""");
        }
        List<String> contentScope = new ArrayList<>();
        if (!contentSites.isEmpty()) {
            p.addValue("contentSites", contentSites);
            contentScope.add("site_id IN (:contentSites)");
        }
        if (includeGlobalContent) contentScope.add("site_id IS NULL");
        if (!contentScope.isEmpty()) {
            parts.add("SELECT id, FALSE AS is_page, title, site_id, status, updated_at FROM contents "
                + "WHERE instance_id = :instance AND archived = FALSE AND (" + String.join(" OR ", contentScope) + ")");
        }
        if (parts.isEmpty()) return List.of();

        Instant now = clock.instant();
        return jdbc.query("SELECT e.*, s.name AS site_name FROM (" + String.join(" UNION ALL ", parts) + ") e "
                + "LEFT JOIN sites s ON s.id = e.site_id AND s.instance_id = :instance "
                + "ORDER BY e.updated_at DESC LIMIT :lim", p,
            (rs, n) -> {
                boolean page = rs.getBoolean("is_page");
                String status = rs.getString("status");
                return new RecentEdit(rs.getObject("id", UUID.class), page, rs.getString("title"),
                    rs.getString("site_name"), statusLabel(status, page), "PUBLISHED".equals(status),
                    relative(rs.getTimestamp("updated_at").toInstant(), now));
            });
    }

    /** Una barra por día, incluidos los días sin visitas. */
    static List<DayBar> bars(LocalDate from, Map<LocalDate, Long> viewsByDay) {
        long peak = viewsByDay.values().stream().mapToLong(Long::longValue).max().orElse(0);
        double slot = 100.0 / DAYS;
        List<DayBar> out = new ArrayList<>(DAYS);
        for (int i = 0; i < DAYS; i++) {
            LocalDate day = from.plusDays(i);
            long views = viewsByDay.getOrDefault(day, 0L);
            double height = peak == 0 ? 0 : 100.0 * views / peak;
            out.add(new DayBar(day.format(DAY_MONTH), views, percent(i * slot), percent(slot),
                percent(100 - height), percent(height)));
        }
        return out;
    }

    static Integer changePercent(long current, long previous) {
        return previous <= 0 ? null : (int) Math.round(100.0 * (current - previous) / previous);
    }

    static String relative(Instant when, Instant now) {
        long minutes = Duration.between(when, now).toMinutes();
        if (minutes < 1) return "hace un momento";
        if (minutes < 60) return "hace " + minutes + " min";
        LocalDate day = LocalDate.ofInstant(when, ZONE);
        LocalDate today = LocalDate.ofInstant(now, ZONE);
        if (day.equals(today)) return "hace " + minutes / 60 + " h";
        if (day.equals(today.minusDays(1))) return "ayer";
        return day.format(day.getYear() == today.getYear() ? DAY_MONTH : DAY_MONTH_YEAR);
    }

    static String statusLabel(String status, boolean page) {
        return switch (status == null ? "" : status) {
            case "PUBLISHED" -> page ? "Publicada" : "Publicado";
            case "REVIEW" -> "En revisión";
            case "APPROVED" -> "Aprobado";
            case "REJECTED" -> "Rechazado";
            case "ARCHIVED" -> "Archivado";
            default -> "Borrador";
        };
    }

    private static String percent(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toPlainString() + "%";
    }
}
