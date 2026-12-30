package io.blocktics.apps.cms.domain;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/**
 * Fechas en que un contenido o una sección se muestra en el sitio (RULE-CONTENT-007).
 * Los dos días están incluidos; sin fechas, siempre es visible. Con {@code yearly} la temporada vuelve
 * cada año desde {@code from}, y puede cruzar el fin de año (15 dic a 10 ene).
 */
public record VisibilityWindow(LocalDate from, LocalDate until, boolean yearly) {

    public enum State { ALWAYS, SCHEDULED, VISIBLE, ENDED }

    public static final VisibilityWindow ALWAYS = new VisibilityWindow(null, null, false);

    /** Misma zona que las visitas y el panel del CMS (ADR-0058). */
    private static final ZoneId ZONE = ZoneId.of("America/Bogota");
    private static final DateTimeFormatter DAY =
        DateTimeFormatter.ofPattern("d MMM yyyy", Locale.forLanguageTag("es-CO"));

    public static LocalDate today() {
        return LocalDate.now(ZONE);
    }

    /** Crea la vigencia y rechaza las fechas que no tienen sentido. */
    public static VisibilityWindow validated(LocalDate from, LocalDate until, boolean yearly) {
        if (from != null && until != null && until.isBefore(from)) {
            throw new IllegalArgumentException("La fecha «Visible hasta» no puede ser anterior a «Visible desde»");
        }
        if (yearly && (from == null || until == null)) {
            throw new IllegalArgumentException("Para repetir cada año, indica las fechas «Visible desde» y «Visible hasta»");
        }
        if (yearly && !until.isBefore(from.plusYears(1))) {
            throw new IllegalArgumentException("Una temporada que se repite cada año debe durar menos de un año");
        }
        return new VisibilityWindow(from, until, yearly);
    }

    /** Igual que {@link #validated}, con fechas en texto ({@code AAAA-MM-DD}); vacío significa sin límite. */
    public static VisibilityWindow parse(String from, String until, boolean yearly) {
        return validated(parseDay(from), parseDay(until), yearly);
    }

    private static LocalDate parseDay(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return LocalDate.parse(raw.trim());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Fecha de visibilidad inválida: " + raw + " (usa AAAA-MM-DD)");
        }
    }

    public State stateOn(LocalDate day) {
        if (from == null && until == null) return State.ALWAYS;
        if (from != null && day.isBefore(from)) return State.SCHEDULED;
        if (repeats()) {
            // La temporada en curso pudo empezar este año o el anterior.
            return inSeason(day, day.getYear()) || inSeason(day, day.getYear() - 1) ? State.VISIBLE : State.SCHEDULED;
        }
        return until != null && day.isAfter(until) ? State.ENDED : State.VISIBLE;
    }

    public boolean visibleOn(LocalDate day) {
        State state = stateOn(day);
        return state == State.ALWAYS || state == State.VISIBLE;
    }

    public boolean visibleToday() {
        return visibleOn(today());
    }

    /** Próximo inicio después de {@code day}; nulo si ya no vuelve a empezar. */
    public LocalDate nextStart(LocalDate day) {
        if (from == null) return null;
        if (day.isBefore(from)) return from;
        if (!repeats()) return null;
        LocalDate thisYear = from.withYear(day.getYear());
        return thisYear.isAfter(day) ? thisYear : from.withYear(day.getYear() + 1);
    }

    /** Una temporada que ya se mostró y vuelve en {@code days} días o menos: conviene revisar precios y fechas. */
    public boolean returnsWithin(LocalDate day, int days) {
        if (!repeats() || stateOn(day) != State.SCHEDULED) return false;
        LocalDate next = nextStart(day);
        return next.isAfter(from) && !next.isAfter(day.plusDays(days));
    }

    /** Texto para el panel: «Programado · desde 1 dic 2027», «Visible · hasta 6 ene 2028», «Terminó · 6 ene 2028». */
    public String label() {
        return labelOn(today());
    }

    String labelOn(LocalDate day) {
        return switch (stateOn(day)) {
            case ALWAYS -> "";
            case SCHEDULED -> "Programado · desde " + DAY.format(nextStart(day));
            case VISIBLE -> until == null ? "Visible" : "Visible · hasta " + DAY.format(currentEnd(day));
            case ENDED -> "Terminó · " + DAY.format(until);
        };
    }

    private boolean repeats() {
        return yearly && from != null && until != null;
    }

    private boolean inSeason(LocalDate day, int startYear) {
        return !day.isBefore(from.withYear(startYear)) && !day.isAfter(endOf(startYear));
    }

    private LocalDate endOf(int startYear) {
        return until.withYear(startYear + until.getYear() - from.getYear());
    }

    private LocalDate currentEnd(LocalDate day) {
        if (!repeats()) return until;
        return endOf(inSeason(day, day.getYear()) ? day.getYear() : day.getYear() - 1);
    }
}
