package io.blocktics.apps.workflows.engine;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Límites {@code min} / {@code max} de campos {@code date} en el schema de un paso.
 *
 * <p>Formatos aceptados: fecha ISO ({@code 2026-12-24}), {@code today} y {@code today+N} /
 * {@code today-N} (días). Se resuelven con la fecha del servidor para pintar el atributo HTML
 * {@code min}/{@code max} y para validar en el servidor (el navegador no es confiable).</p>
 */
public final class FieldDateBounds {

    private static final Pattern RELATIVE = Pattern.compile("^today\\s*(?:([+-])\\s*(\\d{1,4}))?$", Pattern.CASE_INSENSITIVE);

    private static Clock clock = Clock.systemDefaultZone();

    private FieldDateBounds() {}

    /** Solo para pruebas. */
    static void useClock(Clock testClock) {
        clock = testClock != null ? testClock : Clock.systemDefaultZone();
    }

    /** Resuelve un límite a fecha concreta, o {@code null} si está vacío o no es válido. */
    public static LocalDate resolve(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        Matcher m = RELATIVE.matcher(value);
        if (m.matches()) {
            LocalDate today = LocalDate.now(clock);
            if (m.group(1) == null) {
                return today;
            }
            long days = Long.parseLong(m.group(2));
            return "-".equals(m.group(1)) ? today.minusDays(days) : today.plusDays(days);
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** Límite resuelto en formato ISO para el atributo HTML, o {@code null}. */
    public static String resolveIso(String raw) {
        LocalDate d = resolve(raw);
        return d != null ? d.toString() : null;
    }

    /**
     * Valida un valor de fecha contra sus límites.
     *
     * @return mensaje de error, o {@code null} si es válido
     */
    public static String validate(String value, String rawMin, String rawMax, String label) {
        LocalDate date;
        try {
            date = LocalDate.parse(value.trim());
        } catch (DateTimeParseException e) {
            return "El campo '" + label + "' debe ser una fecha válida (AAAA-MM-DD)";
        }
        LocalDate min = resolve(rawMin);
        if (min != null && date.isBefore(min)) {
            return "El campo '" + label + "' debe ser igual o posterior al " + min;
        }
        LocalDate max = resolve(rawMax);
        if (max != null && date.isAfter(max)) {
            return "El campo '" + label + "' debe ser igual o anterior al " + max;
        }
        return null;
    }
}
