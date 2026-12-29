package io.blocktics.objects.dashboard;

import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;

/** Periodos de los bloques, relativos a hoy. */
public final class DashboardDates {

    public static final List<String> PRESETS = List.of(
        "hoy", "manana", "ayer", "proximos7", "ultimos7", "ultimos30", "ultimos90", "este_mes", "mes_anterior",
        "este_anio", "desde_hoy");

    private DashboardDates() {}

    /** Rango {desde, hasta} (incluidos; {@code null} = abierto) o {@code null} si el periodo no aplica. */
    public static LocalDate[] range(String preset, LocalDate today) {
        if (preset == null || preset.isEmpty()) return null;
        return switch (preset) {
            case "hoy" -> new LocalDate[]{today, today};
            case "manana" -> new LocalDate[]{today.plusDays(1), today.plusDays(1)};
            case "ayer" -> new LocalDate[]{today.minusDays(1), today.minusDays(1)};
            case "proximos7" -> new LocalDate[]{today, today.plusDays(6)};
            case "ultimos7" -> new LocalDate[]{today.minusDays(6), today};
            case "ultimos30" -> new LocalDate[]{today.minusDays(29), today};
            case "ultimos90" -> new LocalDate[]{today.minusDays(89), today};
            case "este_mes" -> new LocalDate[]{today.withDayOfMonth(1), today.with(TemporalAdjusters.lastDayOfMonth())};
            case "mes_anterior" -> {
                LocalDate m = today.minusMonths(1);
                yield new LocalDate[]{m.withDayOfMonth(1), m.with(TemporalAdjusters.lastDayOfMonth())};
            }
            case "este_anio" -> new LocalDate[]{today.withDayOfYear(1), today.with(TemporalAdjusters.lastDayOfYear())};
            case "desde_hoy" -> new LocalDate[]{today, null};
            default -> null;
        };
    }

    /**
     * Periodo anterior comparable: el mes o el año calendario anterior para los periodos de mes y año; para los demás,
     * los mismos días justo antes. {@code null} si el periodo no se puede comparar (futuro o abierto).
     */
    public static LocalDate[] previous(String preset, LocalDate today) {
        if (preset == null || preset.isEmpty()) return null;
        return switch (preset) {
            case "este_mes" -> range("mes_anterior", today);
            case "mes_anterior" -> range("mes_anterior", today.minusMonths(1));
            case "este_anio" -> {
                LocalDate y = today.minusYears(1);
                yield new LocalDate[]{y.withDayOfYear(1), y.with(TemporalAdjusters.lastDayOfYear())};
            }
            case "hoy", "ayer", "ultimos7", "ultimos30", "ultimos90" -> {
                LocalDate[] r = range(preset, today);
                long days = java.time.temporal.ChronoUnit.DAYS.between(r[0], r[1]) + 1;
                yield new LocalDate[]{r[0].minusDays(days), r[1].minusDays(days)};
            }
            default -> null;
        };
    }

    /** Cómo se nombra el periodo anterior tras «frente»: «al mes anterior», «a ayer». */
    public static String previousLabel(String preset) {
        if (preset == null) return "";
        return switch (preset) {
            case "hoy" -> "a ayer";
            case "ayer" -> "a anteayer";
            case "este_mes" -> "al mes anterior";
            case "mes_anterior" -> "al mes previo";
            case "este_anio" -> "al año anterior";
            case "ultimos7" -> "a los 7 días previos";
            case "ultimos30" -> "a los 30 días previos";
            case "ultimos90" -> "a los 90 días previos";
            default -> "al periodo anterior";
        };
    }

    public static String label(String preset) {
        if (preset == null) return "Todo";
        return switch (preset) {
            case "hoy" -> "Hoy";
            case "manana" -> "Mañana";
            case "ayer" -> "Ayer";
            case "proximos7" -> "Próximos 7 días";
            case "ultimos7" -> "Últimos 7 días";
            case "ultimos30" -> "Últimos 30 días";
            case "ultimos90" -> "Últimos 90 días";
            case "mes_anterior" -> "Mes anterior";
            case "este_mes" -> "Este mes";
            case "este_anio" -> "Este año";
            case "desde_hoy" -> "Desde hoy";
            default -> "Todo";
        };
    }
}
