package io.blocktics.monitoring.web;

import io.blocktics.monitoring.service.MonitoringService.AppActivityDto;
import io.blocktics.monitoring.service.MonitoringService.OverviewDto;
import io.blocktics.monitoring.service.ResourceReader.DatabasePoolDto;
import io.blocktics.monitoring.service.ResourceReader.ResourcesDto;
import io.blocktics.monitoring.service.ResourceReader.ThreadsDto;
import io.blocktics.monitoring.service.ResourceReader.UsageDto;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Datos ya calculados de los velocímetros y las donas; las plantillas solo los dibujan en SVG. */
public class MonitoringCharts {

    static final int HIGH_PERCENT = 75;
    static final int CRITICAL_PERCENT = 90;
    /** Más partes no se distinguen de un vistazo: el resto va junto. */
    static final int MAX_APPS = 5;

    /** Colores distinguibles también con daltonismo, en este orden. */
    private static final List<String> APP_COLORS = List.of("#257de0", "#f47230", "#00b894", "#f2a600", "#ee7fac");
    private static final String NEUTRAL = "#9ca3af";
    private static final String NORMAL_COLOR = "#2563eb";
    private static final String HIGH_COLOR = "#f59e0b";
    private static final String CRITICAL_COLOR = "#dc2626";

    /** {@code warning}: el nivel en palabras, para que no dependa solo del color; nulo si es normal. */
    public record GaugeDto(String title, int percent, String value, String detail, String color, String warning) {}

    /** {@code percent} y {@code start} sobre una circunferencia de 100. */
    public record SliceDto(String name, long value, double percent, double start, String color) {}

    public record DonutDto(long total, List<SliceDto> slices) {}

    public record BarDto(String name, long millis, long percent) {}

    private record Part(String name, long value, String color) {}

    private final OverviewDto overview;
    private final MonitoringFormat fmt;

    public MonitoringCharts(OverviewDto overview, MonitoringFormat fmt) {
        this.overview = overview;
        this.fmt = fmt;
    }

    /** Los tres que caben en la tarjeta del inicio. */
    public List<GaugeDto> summary() {
        return List.of(cpu(), totalMemory(), disk());
    }

    public List<GaugeDto> gauges() {
        List<GaugeDto> gauges = new ArrayList<>(List.of(cpu(), heap(), totalMemory(), disk()));
        DatabasePoolDto db = overview.resources().database();
        if (db != null) {
            gauges.add(gauge("Conexiones a la base", new UsageDto(db.active(), db.max()).percent(),
                db.active() + " de " + db.max(), db.idle() + " libres · " + db.waiting() + " en espera"));
        }
        return gauges;
    }

    public DonutDto requestsByApp() {
        List<AppActivityDto> used = overview.apps().stream().filter(a -> a.activity().requests() > 0)
            .sorted(Comparator.comparingLong((AppActivityDto a) -> a.activity().requests()).reversed()).toList();
        List<Part> parts = new ArrayList<>();
        // Por nombre y no por uso: así una app no cambia de color cuando otra la adelanta
        List<AppActivityDto> main = used.stream().limit(MAX_APPS).sorted(Comparator.comparing(AppActivityDto::name)).toList();
        for (int i = 0; i < main.size(); i++) {
            parts.add(new Part(main.get(i).name(), main.get(i).activity().requests(), APP_COLORS.get(i)));
        }
        parts.add(new Part("Otras", used.stream().skip(MAX_APPS).mapToLong(a -> a.activity().requests()).sum(), NEUTRAL));
        return donut(parts);
    }

    public DonutDto threads() {
        ThreadsDto threads = overview.threads();
        return donut(List.of(
            new Part("Activos", threads.runnable(), NORMAL_COLOR),
            new Part("En espera", threads.waiting(), NEUTRAL),
            new Part("Bloqueados", threads.blocked().size(), CRITICAL_COLOR)));
    }

    /** Tiempo medio de respuesta, primero la más lenta. */
    public List<BarDto> responseTimes() {
        List<AppActivityDto> slowest = overview.apps().stream().filter(a -> a.activity().requests() > 0)
            .sorted(Comparator.comparingLong((AppActivityDto a) -> a.activity().averageMillis()).reversed())
            .limit(MAX_APPS).toList();
        long max = slowest.isEmpty() ? 0 : slowest.getFirst().activity().averageMillis();
        return slowest.stream().map(a -> new BarDto(a.name(), a.activity().averageMillis(),
            max == 0 ? 0 : Math.max(1, a.activity().averageMillis() * 100 / max))).toList();
    }

    private GaugeDto cpu() {
        ResourcesDto res = overview.resources();
        String processors = res.processors() + (res.processors() == 1 ? " procesador" : " procesadores");
        return gauge("CPU de BlockTics", res.appCpuPercent(), fmt.percent(res.appCpuPercent()),
            res.serverCpuPercent() == null ? processors : processors + " · servidor: " + res.serverCpuPercent() + " %");
    }

    private GaugeDto heap() {
        ResourcesDto res = overview.resources();
        String limit = fmt.bytes(res.heap().used()) + " de " + fmt.bytes(res.heap().max());
        return gauge("Memoria de BlockTics", res.heap().percent(), fmt.percent(res.heap().percent()),
            res.processMemory() == null ? limit : limit + " · en total ocupa " + fmt.bytes(res.processMemory()));
    }

    private GaugeDto totalMemory() {
        ResourcesDto res = overview.resources();
        return usage(res.memoryLimited() ? "Memoria del contenedor" : "Memoria del servidor", res.totalMemory(), "");
    }

    private GaugeDto disk() {
        ResourcesDto res = overview.resources();
        return usage("Disco del servidor", res.disk(),
            res.dataBytes() == null ? "" : " · los datos de BlockTics ocupan " + fmt.bytes(res.dataBytes()));
    }

    private GaugeDto usage(String title, UsageDto usage, String more) {
        return gauge(title, usage.percent(), fmt.percent(usage.percent()),
            fmt.bytes(usage.used()) + " de " + fmt.bytes(usage.max()) + more);
    }

    private static GaugeDto gauge(String title, int percent, String value, String detail) {
        if (percent >= CRITICAL_PERCENT) return new GaugeDto(title, percent, value, detail, CRITICAL_COLOR, "Casi al límite");
        if (percent >= HIGH_PERCENT) return new GaugeDto(title, percent, value, detail, HIGH_COLOR, "Alto");
        return new GaugeDto(title, percent, value, detail, NORMAL_COLOR, null);
    }

    private static DonutDto donut(List<Part> parts) {
        long total = parts.stream().mapToLong(Part::value).sum();
        List<SliceDto> slices = new ArrayList<>();
        double start = 0;
        for (Part part : parts) {
            if (part.value() == 0) continue;
            double percent = part.value() * 100.0 / total;
            slices.add(new SliceDto(part.name(), part.value(), percent, start, part.color()));
            start += percent;
        }
        return new DonutDto(total, slices);
    }
}
