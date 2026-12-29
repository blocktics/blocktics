package io.blocktics.objects.dashboard;

import io.blocktics.objects.domain.Dashboard;
import io.blocktics.objects.repository.DashboardRepository;
import io.blocktics.platform.api.DashboardDataProvider;
import io.blocktics.platform.api.DashboardDataProvider.Bucket;
import io.blocktics.platform.api.DashboardDataProvider.SourceInfo;
import io.blocktics.platform.api.ObjectProvisioningAPI;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.event.DynamicPermissionsChangedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Tableros: guardarlos, validar sus bloques contra las fuentes y calcular lo que muestra cada bloque. */
@Service
@Transactional
public class DashboardService {

    private static final Logger log = LoggerFactory.getLogger(DashboardService.class);
    private static final Locale ES = Locale.of("es", "CO");

    /**
     * Un valor de un bloque ya listo para mostrar. {@code share}: 0–100 respecto al mayor (barras) o al total (embudo,
     * proporciones). {@code slot}: color en la barra de proporciones (0–5 en orden fijo; 6 = «Otros», gris).
     */
    public record Item(String label, BigDecimal value, String text, int share, int slot) {
        public Item(String label, BigDecimal value, String text, int share) {
            this(label, value, text, share, 0);
        }
    }

    /** Comparación de una cifra con el periodo anterior. {@code direction}: 1 sube, -1 baja, 0 igual. */
    public record Compare(String text, int direction, String against, String previous) {}

    /** Punto de la línea en el lienzo de 0–300 × 0–120. */
    public record Point(double x, double y, String label, String text) {}

    /** Línea por fecha ya trazada: {@code path} (la línea) y {@code area} (relleno bajo ella). */
    public record Line(String path, String area, List<Point> points, String max) {}

    /** Un registro en un bloque de lista. */
    public record Row(String title, String detail, String href) {}

    /** Bloque calculado. {@code error}: mensaje si no se pudo calcular (el resto del tablero sigue). */
    public record BlockView(int index, DashboardBlock block, String period, String total, List<Item> items,
                            List<Row> rows, String error, Compare compare, Line line) {
        public BlockView(int index, DashboardBlock block, String period, String total, List<Item> items,
                         List<Row> rows, String error) {
            this(index, block, period, total, items, rows, error, null, null);
        }
    }

    /** Partes que se muestran en la barra de proporciones; el resto se junta en «Otros». */
    static final int SPLIT_PARTS = 5;

    private final DashboardRepository repository;
    private final ObjectProvider<DashboardDataProvider> providers;
    private final PlatformAPI platformAPI;

    public DashboardService(DashboardRepository repository, ObjectProvider<DashboardDataProvider> providers, PlatformAPI platformAPI) {
        this.repository = repository;
        this.providers = providers;
        this.platformAPI = platformAPI;
    }

    // ── Tableros ───────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<Dashboard> findAll() {
        return repository.findByInstanceIdOrderByPositionAscNameAsc(instanceId());
    }

    @Transactional(readOnly = true)
    public Optional<Dashboard> find(UUID id) {
        return repository.findByIdAndInstanceId(id, instanceId());
    }

    /** Tablero por código en una instancia dada (el widget de páginas no depende del tenant de la sesión). */
    @Transactional(readOnly = true)
    public Optional<Dashboard> findByCode(UUID instanceId, String code) {
        if (instanceId == null || code == null || code.isBlank()) return Optional.empty();
        return repository.findByInstanceIdAndCode(instanceId, code.trim().toLowerCase(java.util.Locale.ROOT));
    }

    public Dashboard save(UUID id, String name, String description, String scope, boolean menu, int position) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("Ponle un nombre al tablero.");
        UUID instanceId = instanceId();
        Dashboard d;
        if (id == null) {
            d = new Dashboard();
            d.setInstanceId(instanceId);
            d.setCode(uniqueCode(instanceId, slug(name)));
        } else {
            d = repository.findByIdAndInstanceId(id, instanceId).orElseThrow(() -> new IllegalArgumentException("Tablero no encontrado."));
        }
        d.setName(name.trim());
        d.setDescription(description != null && !description.isBlank() ? description.trim() : null);
        d.setScope(scope);
        d.setMenu(menu);
        d.setPosition(position);
        Dashboard saved = repository.save(d);
        permissionsChanged(instanceId);
        return saved;
    }

    public void delete(UUID id) {
        UUID instanceId = instanceId();
        repository.findByIdAndInstanceId(id, instanceId).ifPresent(d -> {
            repository.delete(d);
            permissionsChanged(instanceId);
        });
    }

    /** ADR-0057 §4: cada tablero tiene su permiso «ver»; cambió la lista o el alcance. */
    private void permissionsChanged(UUID instanceId) {
        if (platformAPI != null && instanceId != null) {
            platformAPI.publishEvent(new DynamicPermissionsChangedEvent(instanceId));
        }
    }

    /** Guarda un bloque nuevo ({@code index < 0}) o reemplaza el de esa posición. */
    public Dashboard saveBlock(UUID dashboardId, int index, Map<String, Object> raw) {
        Dashboard d = find(dashboardId).orElseThrow(() -> new IllegalArgumentException("Tablero no encontrado."));
        DashboardBlock parsed = DashboardBlock.of(raw);
        Map<String, Object> block = DashboardBlock.validate(raw, sources(d.getInstanceId()).get(parsed.source()));
        List<Map<String, Object>> blocks = new ArrayList<>(d.getBlocks());
        if (index >= 0 && index < blocks.size()) blocks.set(index, block);
        else blocks.add(block);
        d.setBlocks(blocks);
        return repository.save(d);
    }

    public Dashboard deleteBlock(UUID dashboardId, int index) {
        Dashboard d = find(dashboardId).orElseThrow(() -> new IllegalArgumentException("Tablero no encontrado."));
        List<Map<String, Object>> blocks = new ArrayList<>(d.getBlocks());
        if (index >= 0 && index < blocks.size()) blocks.remove(index);
        d.setBlocks(blocks);
        return repository.save(d);
    }

    /** Mueve un bloque una posición ({@code delta} = -1 arriba, +1 abajo). */
    public Dashboard moveBlock(UUID dashboardId, int index, int delta) {
        Dashboard d = find(dashboardId).orElseThrow(() -> new IllegalArgumentException("Tablero no encontrado."));
        List<Map<String, Object>> blocks = new ArrayList<>(d.getBlocks());
        int target = index + delta;
        if (index >= 0 && index < blocks.size() && target >= 0 && target < blocks.size()) {
            Collections.swap(blocks, index, target);
            d.setBlocks(blocks);
            return repository.save(d);
        }
        return d;
    }

    /** Aprovisionamiento declarativo: crea el tablero si no existe; omite (con aviso) los bloques que no validan. */
    public boolean ensureFromSpec(UUID instanceId, ObjectProvisioningAPI.DashboardSpec spec) {
        if (spec == null || spec.name() == null || spec.name().isBlank()) return false;
        String code = spec.code() != null && !spec.code().isBlank() ? slug(spec.code()) : slug(spec.name());
        if (repository.existsByInstanceIdAndCode(instanceId, code)) return false;
        Map<String, SourceInfo> sources = sources(instanceId);
        List<Map<String, Object>> blocks = new ArrayList<>();
        for (Map<String, Object> raw : spec.blocks() != null ? spec.blocks() : List.<Map<String, Object>>of()) {
            try {
                blocks.add(DashboardBlock.validate(raw, sources.get(DashboardBlock.of(raw).source())));
            } catch (IllegalArgumentException e) {
                log.warn("Tablero '{}': bloque '{}' omitido: {}", code, raw != null ? raw.get("title") : null, e.getMessage());
            }
        }
        Dashboard d = new Dashboard();
        d.setInstanceId(instanceId);
        d.setCode(code);
        d.setName(spec.name().trim());
        d.setDescription(spec.description());
        d.setScope(spec.scope());
        d.setMenu(spec.menu());
        d.setPosition((int) repository.findByInstanceIdOrderByPositionAscNameAsc(instanceId).stream().count());
        d.setBlocks(blocks);
        repository.save(d);
        permissionsChanged(instanceId);
        log.info("Tablero '{}' creado con {} bloques", code, blocks.size());
        return true;
    }

    // ── Fuentes ────────────────────────────────────────────────────────────

    /** Fuentes de la instancia, por clave {@code tipo:código}, en orden. */
    @Transactional(readOnly = true)
    public Map<String, SourceInfo> sources(UUID instanceId) {
        Map<String, SourceInfo> out = new LinkedHashMap<>();
        providers.orderedStream().forEach(p -> {
            try {
                for (SourceInfo s : p.listSources(instanceId)) out.put(p.sourceType() + ":" + s.code(), s);
            } catch (Exception e) {
                log.warn("Fuente de tableros '{}' no disponible: {}", p.sourceType(), e.getMessage());
            }
        });
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, SourceInfo> sources() {
        return sources(instanceId());
    }

    // ── Cálculo ────────────────────────────────────────────────────────────

    /**
     * Calcula todos los bloques del tablero.
     *
     * @param siteId    sitio para filtrar ({@code null} = todos)
     * @param siteNames nombres de sitio por id (para agrupar por sitio)
     */
    @Transactional(readOnly = true)
    public List<BlockView> render(Dashboard dashboard, UUID siteId, Map<String, String> siteNames, LocalDate today, String zone) {
        Map<String, SourceInfo> sources = sources(dashboard.getInstanceId());
        Map<String, DashboardDataProvider> byType = new HashMap<>();
        providers.orderedStream().forEach(p -> byType.putIfAbsent(p.sourceType(), p));
        List<BlockView> out = new ArrayList<>();
        List<Map<String, Object>> blocks = dashboard.getBlocks();
        for (int i = 0; i < blocks.size(); i++) {
            DashboardBlock b = DashboardBlock.of(blocks.get(i));
            String period = b.range().isEmpty() ? null : DashboardDates.label(b.range());
            try {
                SourceInfo source = sources.get(b.source());
                DashboardDataProvider provider = byType.get(b.sourceType());
                if (source == null || provider == null) throw new IllegalArgumentException("La fuente «" + b.source() + "» ya no existe.");
                out.add(compute(i, b, source, provider, dashboard.getInstanceId(), siteId, siteNames, today, zone, period));
            } catch (Exception e) {
                out.add(new BlockView(i, b, period, null, List.of(), List.of(),
                    e instanceof IllegalArgumentException ? e.getMessage() : "No se pudo calcular este bloque."));
                if (!(e instanceof IllegalArgumentException)) log.warn("Tablero '{}', bloque {}: {}", dashboard.getCode(), i, e.toString());
            }
        }
        return out;
    }

    private BlockView compute(int index, DashboardBlock b, SourceInfo source, DashboardDataProvider provider, UUID instanceId,
                              UUID siteId, Map<String, String> siteNames, LocalDate today, String zone, String period) {
        LocalDate[] range = DashboardDates.range(b.range(), today);
        DashboardDataProvider.AggregateQuery q = new DashboardDataProvider.AggregateQuery(
            b.sourceCode(), b.metric(), b.field(),
            "number".equals(b.display()) || "records".equals(b.display()) ? null : emptyToNull(b.groupBy()),
            b.filters(), emptyToNull(b.dateField()), range != null ? range[0] : null, range != null ? range[1] : null,
            b.groupsByDate() ? 400 : b.limit(), zone);

        if ("records".equals(b.display())) {
            List<Row> rows = new ArrayList<>();
            String dateField = emptyToNull(b.dateField());
            for (Map<String, Object> r : provider.records(instanceId, siteId, q, dateField, dateField != null)) {
                Object t = source.titleField() != null ? r.get(source.titleField()) : null;
                String detail = dateField != null && r.get(dateField) != null ? dateText(r.get(dateField)) : null;
                rows.add(new Row(t != null && !t.toString().isBlank() ? t.toString() : "Sin título", detail,
                    "/admin/objects/" + source.code() + "/entries/" + r.get("id") + "/edit"));
            }
            return new BlockView(index, b, period, null, List.of(), rows, null);
        }

        List<Bucket> buckets = provider.aggregate(instanceId, siteId, q);
        if (q.groupBy() == null) {
            BigDecimal v = buckets.isEmpty() ? BigDecimal.ZERO : buckets.get(0).value();
            Compare compare = null;
            LocalDate[] prev = b.compare() ? DashboardDates.previous(b.range(), today) : null;
            if (prev != null) {
                DashboardDataProvider.AggregateQuery pq = new DashboardDataProvider.AggregateQuery(
                    q.sourceCode(), q.metric(), q.metricField(), null, q.filters(), q.dateField(), prev[0], prev[1], q.limit(), zone);
                List<Bucket> pb = provider.aggregate(instanceId, siteId, pq);
                BigDecimal before = pb.isEmpty() ? BigDecimal.ZERO : pb.get(0).value();
                compare = compare(v, before, b);
            }
            return new BlockView(index, b, period, format(v, b), List.of(), List.of(), null, compare, null);
        }
        if (b.groupsByDate()) {
            buckets = fillDates(buckets, b.groupBy().substring(DashboardDataProvider.GROUP_DATE_PREFIX.length()),
                range != null ? range[0] : null, range != null ? range[1] : null);
        }
        if (b.groupsByDate() && buckets.size() > b.limit() * 4) buckets = buckets.subList(buckets.size() - b.limit() * 4, buckets.size());

        BigDecimal total = BigDecimal.ZERO;
        BigDecimal max = BigDecimal.ZERO;
        for (Bucket x : buckets) {
            total = total.add(x.value());
            if (x.value().compareTo(max) > 0) max = x.value();
        }
        boolean split = "split".equals(b.display());
        BigDecimal base = "funnel".equals(b.display()) || split ? total : max;
        List<Item> items = new ArrayList<>();
        BigDecimal others = BigDecimal.ZERO;
        for (int i = 0; i < buckets.size(); i++) {
            Bucket x = buckets.get(i);
            if (split && x.value().signum() == 0) continue;
            if (split && i >= SPLIT_PARTS) {
                others = others.add(x.value());
                continue;
            }
            items.add(new Item(keyLabel(x.key(), b, source, siteNames), x.value(), format(x.value(), b), share(x.value(), base), i));
        }
        if (split && others.signum() > 0) items.add(new Item("Otros", others, format(others, b), share(others, base), 6));
        String totalText = "avg".equals(b.metric()) ? null : format(total, b);
        Line line = "line".equals(b.display()) ? line(items, max, b) : null;
        return new BlockView(index, b, period, totalText, items, List.of(), null, null, line);
    }

    private static int share(BigDecimal v, BigDecimal base) {
        return base.signum() > 0 ? v.multiply(BigDecimal.valueOf(100)).divide(base, 0, RoundingMode.HALF_UP).intValue() : 0;
    }

    /** Cambio frente al periodo anterior, en porcentaje. Sin base (antes 0) se dice «Nuevo». */
    static Compare compare(BigDecimal now, BigDecimal before, DashboardBlock b) {
        String against = DashboardDates.previousLabel(b.range());
        String prevText = format(before, b);
        int dir = now.compareTo(before);
        if (before.signum() == 0) {
            return now.signum() == 0 ? new Compare("Sin cambio", 0, against, prevText) : new Compare("Nuevo", 1, against, prevText);
        }
        BigDecimal pct = now.subtract(before).multiply(BigDecimal.valueOf(100)).divide(before.abs(), 0, RoundingMode.HALF_UP);
        if (pct.signum() == 0) return new Compare("Sin cambio", 0, against, prevText);
        return new Compare((pct.signum() > 0 ? "+" : "−") + pct.abs().toPlainString() + " %", Integer.signum(dir), against, prevText);
    }

    /** Traza la línea en un lienzo de 300 × 120 (márgenes de 6) con la escala desde cero. */
    static Line line(List<Item> items, BigDecimal max, DashboardBlock b) {
        if (items.isEmpty()) return null;
        double w = 300, h = 120, pad = 6;
        double top = max.signum() > 0 ? max.doubleValue() : 1;
        int n = items.size();
        List<Point> pts = new ArrayList<>();
        StringBuilder path = new StringBuilder();
        for (int i = 0; i < n; i++) {
            double x = n == 1 ? w / 2 : pad + (w - 2 * pad) * i / (n - 1);
            double y = h - pad - (h - 2 * pad) * items.get(i).value().doubleValue() / top;
            pts.add(new Point(round(x), round(y), items.get(i).label(), items.get(i).text()));
            path.append(i == 0 ? "M" : " L").append(round(x)).append(' ').append(round(y));
        }
        String area = path + " L" + pts.get(n - 1).x() + ' ' + (h - pad) + " L" + pts.get(0).x() + ' ' + (h - pad) + " Z";
        return new Line(path.toString(), area, pts, format(max, b));
    }

    private static double round(double v) {
        return Math.round(v * 10) / 10.0;
    }

    /**
     * Ordena los grupos por fecha y agrega en cero los días, semanas o meses sin datos, para que las columnas
     * representen tiempo seguido. El tramo va del inicio del periodo (o el primer dato) al fin (o el último dato).
     */
    static List<Bucket> fillDates(List<Bucket> buckets, String unit, LocalDate from, LocalDate to) {
        Map<LocalDate, BigDecimal> byDate = new TreeMap<>();
        for (Bucket x : buckets) {
            try {
                if (x.key() != null) byDate.put(LocalDate.parse(x.key()), x.value());
            } catch (Exception ignored) {
                // clave que no es fecha: se descarta
            }
        }
        if (byDate.isEmpty() && (from == null || to == null)) return List.of();
        LocalDate start = truncate(from != null ? from : ((TreeMap<LocalDate, BigDecimal>) byDate).firstKey(), unit);
        LocalDate end = truncate(to != null ? to : ((TreeMap<LocalDate, BigDecimal>) byDate).lastKey(), unit);
        if (!byDate.isEmpty()) {
            LocalDate first = ((TreeMap<LocalDate, BigDecimal>) byDate).firstKey();
            LocalDate last = ((TreeMap<LocalDate, BigDecimal>) byDate).lastKey();
            if (first.isBefore(start)) start = first;
            if (last.isAfter(end)) end = last;
        }
        List<Bucket> out = new ArrayList<>();
        for (LocalDate d = start; !d.isAfter(end) && out.size() < 400; d = next(d, unit)) {
            out.add(new Bucket(d.toString(), byDate.getOrDefault(d, BigDecimal.ZERO)));
        }
        return out;
    }

    private static LocalDate truncate(LocalDate d, String unit) {
        return switch (unit) {
            case "week" -> d.with(java.time.DayOfWeek.MONDAY);
            case "month" -> d.withDayOfMonth(1);
            default -> d;
        };
    }

    private static LocalDate next(LocalDate d, String unit) {
        return switch (unit) {
            case "week" -> d.plusWeeks(1);
            case "month" -> d.plusMonths(1);
            default -> d.plusDays(1);
        };
    }

    private static String keyLabel(String key, DashboardBlock b, SourceInfo source, Map<String, String> siteNames) {
        if (key == null || key.isBlank()) return "Sin dato";
        if (DashboardDataProvider.GROUP_SITE.equals(b.groupBy())) {
            String n = siteNames != null ? siteNames.get(key) : null;
            return n != null ? n : "Otro sitio";
        }
        if (b.groupsByDate()) {
            try {
                LocalDate d = LocalDate.parse(key);
                return switch (b.groupBy().substring(DashboardDataProvider.GROUP_DATE_PREFIX.length())) {
                    case "month" -> DateTimeFormatter.ofPattern("MMM yyyy", ES).format(d);
                    case "week" -> "Sem. " + DateTimeFormatter.ofPattern("d MMM", ES).format(d);
                    default -> DateTimeFormatter.ofPattern("EEE d MMM", ES).format(d);
                };
            } catch (Exception e) {
                return key;
            }
        }
        if ("true".equalsIgnoreCase(key)) return "Sí";
        if ("false".equalsIgnoreCase(key)) return "No";
        String configured = source.labels().get(key);
        if (configured != null) return configured;
        String human = key.replace('_', ' ').replace('-', ' ').trim();
        return human.isEmpty() ? key : Character.toUpperCase(human.charAt(0)) + human.substring(1);
    }

    static String format(BigDecimal v, DashboardBlock b) {
        DecimalFormatSymbols sym = new DecimalFormatSymbols(ES);
        sym.setGroupingSeparator('.');
        sym.setDecimalSeparator(',');
        DecimalFormat f = new DecimalFormat("avg".equals(b.metric()) ? "#,##0.#" : "#,##0", sym);
        String n = f.format(v == null ? BigDecimal.ZERO : v);
        return b.money() ? "$ " + n : n;
    }

    private static String dateText(Object v) {
        try {
            LocalDate d = v instanceof java.sql.Date sd ? sd.toLocalDate() : LocalDate.parse(v.toString().substring(0, 10));
            return DateTimeFormatter.ofPattern("EEE d MMM", ES).format(d);
        } catch (Exception e) {
            return v.toString();
        }
    }

    // ── utilidades ─────────────────────────────────────────────────────────

    private UUID instanceId() {
        return platformAPI.currentTenant().instanceId();
    }

    private String uniqueCode(UUID instanceId, String base) {
        String code = base.isEmpty() ? "tablero" : base;
        String candidate = code;
        int n = 2;
        while (repository.existsByInstanceIdAndCode(instanceId, candidate)) candidate = code + "-" + n++;
        return candidate;
    }

    static String slug(String s) {
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        n = n.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        return n.length() > 90 ? n.substring(0, 90) : n;
    }

    private static String emptyToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
