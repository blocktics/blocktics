package io.blocktics.monitoring.web;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

/** Textos de las pantallas de monitoreo: tamaños, duraciones y estados en lenguaje claro. */
public class MonitoringFormat {

    private static final Locale SPANISH = Locale.of("es");
    private static final long GB = 1024L * 1024 * 1024;
    private static final long MB = 1024L * 1024;

    public String bytes(long bytes) {
        return bytes >= GB ? String.format(SPANISH, "%.1f GB", bytes / (double) GB) : bytes / MB + " MB";
    }

    /** La CPU nunca es cero del todo: en reposo se redondea hacia abajo. */
    public String percent(int percent) {
        return percent == 0 ? "< 1 %" : percent + " %";
    }

    /** Las dos unidades mayores: «3 días 4 h», «5 h 12 min», «40 s». */
    public String duration(Duration duration) {
        long days = duration.toDays();
        if (days > 0) return days + (days == 1 ? " día " : " días ") + duration.toHoursPart() + " h";
        if (duration.toHours() > 0) return duration.toHours() + " h " + duration.toMinutesPart() + " min";
        if (duration.toMinutes() > 0) return duration.toMinutes() + " min";
        return duration.toSeconds() + " s";
    }

    public String ago(Instant instant) {
        Duration elapsed = Duration.between(instant, Instant.now());
        return elapsed.toMinutes() < 1 ? "hace un momento" : "hace " + duration(elapsed);
    }

    public String millis(long millis) {
        return millis >= 1000 ? String.format(SPANISH, "%.1f s", millis / 1000.0) : millis + " ms";
    }

    public String state(Thread.State state) {
        return switch (state) {
            case BLOCKED -> "Bloqueada";
            case WAITING, TIMED_WAITING -> "Esperando";
            default -> "En proceso";
        };
    }
}
