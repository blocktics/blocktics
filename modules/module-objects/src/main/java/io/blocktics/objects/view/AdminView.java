package io.blocktics.objects.view;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Vista de gestión de un Objeto Dinámico en el panel (capa 2): cómo se listan sus registros y cómo se
 * edita cada uno, pensada para usuarios no técnicos. Se guarda como JSON en {@code object_definitions.admin_view}.
 *
 * <pre>
 * {
 *   "list": "cards" | "board" | "table",
 *   "title": "nombre", "subtitle": "categoria", "image": "imagen", "date": "fecha_entrega",
 *   "groupBy": "estado",                    // columnas del tablero y filtro rápido (campo select)
 *   "toggles": ["activo", "destacado"],     // interruptores en la lista (campos boolean)
 *   "badges": ["marca"],                    // etiquetas en la tarjeta
 *   "details": ["franja_horaria", "total_estimado"], // líneas «Etiqueta: valor» en la tarjeta
 *   "money": ["precio_desde"],              // números que se muestran como pesos ($ 85.000)
 *   "phone": "cliente_telefono", "phoneCountryCode": "57", // botón de WhatsApp
 *   "sort": "orden", "sortDirection": "asc",
 *   "sections": [{"title": "Precio", "fields": ["precio_desde", "variantes"]}],
 *   "labels": {"en_preparacion": "En preparación"},
 *   "menu": true, "menuLabel": "Pedidos"     // entrada propia en «Gestión del Sitio»
 * }
 * </pre>
 */
public final class AdminView {

    public static final String LIST_TABLE = "table";
    public static final String LIST_CARDS = "cards";
    public static final String LIST_BOARD = "board";
    private static final Set<String> LIST_MODES = Set.of(LIST_TABLE, LIST_CARDS, LIST_BOARD);

    /** Filtros rápidos por fecha (sobre {@link #dateField()}). */
    public static final List<String> DATE_PRESETS = List.of("hoy", "manana", "semana", "proximos", "pasados");

    /** Sección del formulario ya resuelta contra los campos del objeto. */
    public record Section(String title, List<Map<String, Object>> fields) {}

    private final String list;
    private final String titleField;
    private final String subtitleField;
    private final String imageField;
    private final String dateField;
    private final String groupBy;
    private final String sortField;
    private final boolean sortAscending;
    private final List<String> toggles;
    private final List<String> badges;
    private final List<String> details;
    private final List<String> money;
    private final String phoneField;
    private final String phoneCountryCode;
    private final List<Map<String, Object>> sections;
    private final Map<String, String> labels;
    private final boolean menu;
    private final String menuLabel;
    /** Tipo y etiqueta de cada campo del objeto (vacíos si la vista se leyó sin campos). */
    private final Map<String, String> fieldTypes = new LinkedHashMap<>();
    private final Map<String, String> fieldLabels = new LinkedHashMap<>();

    private AdminView(Map<String, Object> raw) {
        Map<String, Object> r = raw != null ? raw : Map.of();
        String mode = str(r.get("list")).toLowerCase(Locale.ROOT);
        this.list = LIST_MODES.contains(mode) ? mode : LIST_TABLE;
        this.titleField = str(r.get("title"));
        this.subtitleField = str(r.get("subtitle"));
        this.imageField = str(r.get("image"));
        this.dateField = str(r.get("date"));
        this.groupBy = str(r.get("groupBy"));
        this.sortField = str(r.get("sort"));
        this.sortAscending = !"desc".equalsIgnoreCase(str(r.get("sortDirection")));
        this.toggles = strList(r.get("toggles"));
        this.badges = strList(r.get("badges"));
        this.details = strList(r.get("details"));
        this.money = strList(r.get("money"));
        this.phoneField = str(r.get("phone"));
        this.phoneCountryCode = str(r.get("phoneCountryCode")).replaceAll("\\D", "");
        this.sections = sectionList(r.get("sections"));
        this.labels = strMap(r.get("labels"));
        this.menu = Boolean.TRUE.equals(r.get("menu")) || "true".equalsIgnoreCase(str(r.get("menu")));
        this.menuLabel = str(r.get("menuLabel"));
    }

    /** Lee la vista guardada (tolerante: lo desconocido se ignora). */
    public static AdminView of(Map<String, Object> raw) {
        return new AdminView(raw);
    }

    /** Lee la vista guardada junto con los campos del objeto, para mostrar valores ({@link #text}). */
    public static AdminView of(Map<String, Object> raw, List<Map<String, Object>> fields) {
        AdminView v = new AdminView(raw);
        for (Map<String, Object> f : fields != null ? fields : List.<Map<String, Object>>of()) {
            if (f.get("name") == null) continue;
            String name = f.get("name").toString();
            v.fieldTypes.put(name, f.get("type") != null ? f.get("type").toString() : "text");
            v.fieldLabels.put(name, f.get("label") != null ? f.get("label").toString() : name);
        }
        return v;
    }

    /**
     * Valida una vista contra los campos del objeto y la devuelve normalizada para guardarla.
     *
     * @throws IllegalArgumentException con un mensaje para el usuario si algo no corresponde
     */
    public static Map<String, Object> validate(Map<String, Object> raw, List<Map<String, Object>> fields) {
        AdminView v = new AdminView(raw);
        Map<String, String> types = new LinkedHashMap<>();
        Map<String, String> labelsByName = new LinkedHashMap<>();
        for (Map<String, Object> f : fields != null ? fields : List.<Map<String, Object>>of()) {
            if (f.get("name") == null) continue;
            String name = f.get("name").toString();
            types.put(name, f.get("type") != null ? f.get("type").toString() : "text");
            labelsByName.put(name, f.get("label") != null ? f.get("label").toString() : name);
        }
        requireField(types, v.titleField, "Título", null);
        requireField(types, v.subtitleField, "Subtítulo", null);
        requireField(types, v.imageField, "Foto", Set.of("image"));
        requireField(types, v.dateField, "Fecha", Set.of("date"));
        requireField(types, v.groupBy, "Agrupar por", Set.of("select"));
        requireField(types, v.sortField, "Ordenar por", null);
        if (!v.sortField.isEmpty() && "repeatable".equals(types.get(v.sortField))) {
            throw new IllegalArgumentException("No se puede ordenar por un campo repetible («" + labelsByName.get(v.sortField) + "»).");
        }
        for (String t : v.toggles) requireField(types, t, "Interruptores", Set.of("boolean"));
        for (String b : v.badges) requireField(types, b, "Etiquetas", null);
        for (String d : v.details) requireField(types, d, "Detalles", null);
        for (String m : v.money) requireField(types, m, "Montos en pesos", Set.of("number"));
        requireField(types, v.phoneField, "WhatsApp", Set.of("phone", "text"));
        if (LIST_BOARD.equals(v.list) && v.groupBy.isEmpty()) {
            throw new IllegalArgumentException("El tablero necesita un campo de selección en «Agrupar por» (por ejemplo, el estado).");
        }
        Set<String> placed = new LinkedHashSet<>();
        for (Map<String, Object> s : v.sections) {
            for (String name : strList(s.get("fields"))) {
                requireField(types, name, "Secciones del formulario", null);
                if (!placed.add(name)) {
                    throw new IllegalArgumentException("El campo «" + labelsByName.get(name) + "» está en más de una sección.");
                }
            }
        }
        return v.toMap();
    }

    private static void requireField(Map<String, String> types, String name, String what, Set<String> allowedTypes) {
        if (name == null || name.isEmpty()) return;
        String type = types.get(name);
        if (type == null) {
            throw new IllegalArgumentException(what + ": el campo «" + name + "» no existe en el objeto.");
        }
        if (allowedTypes != null && !allowedTypes.contains(type)) {
            throw new IllegalArgumentException(what + ": el campo «" + name + "» debe ser de tipo " + String.join(" o ", allowedTypes) + ".");
        }
    }

    /** Forma normalizada para guardar en BD. */
    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("list", list);
        putIfPresent(m, "title", titleField);
        putIfPresent(m, "subtitle", subtitleField);
        putIfPresent(m, "image", imageField);
        putIfPresent(m, "date", dateField);
        putIfPresent(m, "groupBy", groupBy);
        putIfPresent(m, "sort", sortField);
        if (!sortField.isEmpty()) m.put("sortDirection", sortAscending ? "asc" : "desc");
        if (!toggles.isEmpty()) m.put("toggles", toggles);
        if (!badges.isEmpty()) m.put("badges", badges);
        if (!details.isEmpty()) m.put("details", details);
        if (!money.isEmpty()) m.put("money", money);
        putIfPresent(m, "phone", phoneField);
        if (!phoneField.isEmpty()) putIfPresent(m, "phoneCountryCode", phoneCountryCode);
        if (!sections.isEmpty()) m.put("sections", sections);
        if (!labels.isEmpty()) m.put("labels", labels);
        if (menu) m.put("menu", true);
        putIfPresent(m, "menuLabel", menuLabel);
        return m;
    }

    // ── Uso desde controladores y plantillas ────────────────────────────────

    public String list() { return list; }
    public boolean isCards() { return LIST_CARDS.equals(list); }
    public boolean isBoard() { return LIST_BOARD.equals(list) && !groupBy.isEmpty(); }
    public boolean isTable() { return !isCards() && !isBoard(); }
    public String titleField() { return titleField; }
    public String subtitleField() { return subtitleField; }
    public String imageField() { return imageField; }
    public String dateField() { return dateField; }
    public String groupBy() { return groupBy; }
    public String sortField() { return sortField; }
    public boolean sortAscending() { return sortAscending; }
    public List<String> toggles() { return toggles; }
    public List<String> badges() { return badges; }
    public List<String> details() { return details; }
    public List<String> money() { return money; }
    public String phoneField() { return phoneField; }
    public String phoneCountryCode() { return phoneCountryCode; }
    public Map<String, String> labels() { return labels; }
    public boolean menu() { return menu; }
    public String menuLabel() { return menuLabel; }
    public List<Map<String, Object>> rawSections() { return sections; }

    /** Texto para mostrar un valor de opción: la etiqueta configurada o el valor legible («en_preparacion» → «En preparacion»). */
    public String label(Object value) {
        if (value == null) return "";
        String v = value.toString();
        String configured = labels.get(v);
        if (configured != null && !configured.isBlank()) return configured;
        String human = v.replace('_', ' ').replace('-', ' ').trim();
        return human.isEmpty() ? v : Character.toUpperCase(human.charAt(0)) + human.substring(1);
    }

    /** Etiqueta del campo («fecha_entrega» → «Fecha de entrega»). */
    public String fieldLabel(String field) {
        String l = fieldLabels.get(field);
        return l != null ? l : label(field);
    }

    public String fieldType(String field) {
        String t = fieldTypes.get(field);
        return t != null ? t : "text";
    }

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.of("es", "CO"));

    /**
     * Valor de un campo listo para mostrar: montos como pesos, opciones con su etiqueta, sí/no, fechas legibles.
     * Vacío si no hay valor.
     */
    public String text(Map<String, Object> row, String field) {
        if (row == null || field == null || field.isEmpty()) return "";
        Object value = row.get(field);
        if (value == null || value.toString().isBlank()) return "";
        String type = fieldType(field);
        if (money.contains(field)) {
            BigDecimal n = number(value);
            return n != null ? "$ " + grouped(n) : value.toString();
        }
        return switch (type) {
            case "select" -> label(value);
            case "boolean" -> (Boolean.TRUE.equals(value) || "true".equalsIgnoreCase(value.toString())) ? "Sí" : "No";
            case "number" -> {
                BigDecimal n = number(value);
                yield n != null ? grouped(n) : value.toString();
            }
            case "date" -> {
                try {
                    LocalDate d = value instanceof java.sql.Date sd ? sd.toLocalDate() : LocalDate.parse(value.toString().substring(0, 10));
                    yield DATE_FMT.format(d);
                } catch (Exception e) {
                    yield value.toString();
                }
            }
            default -> value.toString();
        };
    }

    /** Enlace de WhatsApp al teléfono del registro, o vacío. Diez dígitos o menos llevan el indicativo configurado. */
    public String whatsappUrl(Map<String, Object> row) {
        if (phoneField.isEmpty() || row == null || row.get(phoneField) == null) return "";
        String digits = row.get(phoneField).toString().replaceAll("\\D", "");
        if (digits.length() < 7) return "";
        if (!phoneCountryCode.isEmpty() && digits.length() <= 10) digits = phoneCountryCode + digits;
        return "https://wa.me/" + digits;
    }

    private static BigDecimal number(Object value) {
        try {
            return value instanceof BigDecimal b ? b : new BigDecimal(value.toString().trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static String grouped(BigDecimal n) {
        DecimalFormatSymbols sym = new DecimalFormatSymbols(Locale.of("es", "CO"));
        sym.setGroupingSeparator('.');
        sym.setDecimalSeparator(',');
        DecimalFormat f = new DecimalFormat("#,##0.##", sym);
        return f.format(n);
    }

    /** Valor para un campo numérico del formulario, sin ceros de relleno («101.0000» → «101»). */
    public String plainNumber(Object value) {
        if (value == null) return "";
        BigDecimal n = number(value);
        return n != null ? n.stripTrailingZeros().toPlainString() : value.toString();
    }

    /** Un campo sí/no está activo en el registro (acepta booleanos y textos «true»/«t»/«1»). */
    public boolean isOn(Map<String, Object> row, String field) {
        if (row == null || field == null) return false;
        Object v = row.get(field);
        if (v instanceof Boolean b) return b;
        if (v == null) return false;
        String t = v.toString().trim().toLowerCase(Locale.ROOT);
        return t.equals("true") || t.equals("t") || t.equals("1") || t.equals("on");
    }

    /** Un campo se puede cambiar desde la lista (interruptor o columna del tablero). */
    public boolean isQuickEditable(String field) {
        return field != null && (toggles.contains(field) || field.equals(groupBy));
    }

    /**
     * Secciones del formulario resueltas contra los campos: las configuradas en orden y, al final, «Otros datos»
     * con los campos que no estén en ninguna. Sin secciones configuradas: una sola sección sin título.
     */
    public List<Section> resolveSections(List<Map<String, Object>> fields) {
        Map<String, Map<String, Object>> byName = new LinkedHashMap<>();
        for (Map<String, Object> f : fields != null ? fields : List.<Map<String, Object>>of()) {
            if (f.get("name") != null) byName.put(f.get("name").toString(), f);
        }
        List<Section> out = new ArrayList<>();
        Set<String> used = new LinkedHashSet<>();
        for (Map<String, Object> s : sections) {
            List<Map<String, Object>> sf = new ArrayList<>();
            for (String name : strList(s.get("fields"))) {
                Map<String, Object> f = byName.get(name);
                if (f != null && used.add(name)) sf.add(f);
            }
            if (!sf.isEmpty()) out.add(new Section(str(s.get("title")), sf));
        }
        List<Map<String, Object>> rest = new ArrayList<>();
        for (Map.Entry<String, Map<String, Object>> e : byName.entrySet()) {
            if (!used.contains(e.getKey())) rest.add(e.getValue());
        }
        if (!rest.isEmpty()) out.add(new Section(out.isEmpty() ? "" : "Otros datos", rest));
        return out;
    }

    /**
     * Rango de fechas de un filtro rápido; {@code null} en un extremo = abierto. Desconocido = sin filtro.
     */
    public static LocalDate[] dateRange(String preset, LocalDate today) {
        if (preset == null) return null;
        return switch (preset) {
            case "hoy" -> new LocalDate[]{today, today};
            case "manana" -> new LocalDate[]{today.plusDays(1), today.plusDays(1)};
            case "semana" -> new LocalDate[]{today, today.plusDays(6)};
            case "proximos" -> new LocalDate[]{today, null};
            case "pasados" -> new LocalDate[]{null, today.minusDays(1)};
            default -> null;
        };
    }

    public static String datePresetLabel(String preset) {
        return switch (preset) {
            case "hoy" -> "Hoy";
            case "manana" -> "Mañana";
            case "semana" -> "Próximos 7 días";
            case "proximos" -> "Desde hoy";
            case "pasados" -> "Pasados";
            default -> "Todas las fechas";
        };
    }

    // ── utilidades ─────────────────────────────────────────────────────────

    private static void putIfPresent(Map<String, Object> m, String key, String value) {
        if (value != null && !value.isEmpty()) m.put(key, value);
    }

    private static String str(Object o) {
        return o == null ? "" : o.toString().trim();
    }

    private static List<String> strList(Object o) {
        List<String> out = new ArrayList<>();
        if (o instanceof List<?> l) {
            for (Object x : l) {
                String s = str(x);
                if (!s.isEmpty() && !out.contains(s)) out.add(s);
            }
        } else if (o instanceof String s && !s.isBlank()) {
            for (String part : s.split(",")) {
                String p = part.trim();
                if (!p.isEmpty() && !out.contains(p)) out.add(p);
            }
        }
        return out;
    }

    private static Map<String, String> strMap(Object o) {
        Map<String, String> out = new LinkedHashMap<>();
        if (o instanceof Map<?, ?> m) {
            for (Map.Entry<?, ?> e : m.entrySet()) {
                String k = str(e.getKey());
                String v = str(e.getValue());
                if (!k.isEmpty() && !v.isEmpty()) out.put(k, v);
            }
        }
        return out;
    }

    private static List<Map<String, Object>> sectionList(Object o) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (o instanceof List<?> l) {
            for (Object x : l) {
                if (x instanceof Map<?, ?> m) {
                    List<String> f = strList(m.get("fields"));
                    if (f.isEmpty()) continue;
                    Map<String, Object> s = new LinkedHashMap<>();
                    s.put("title", str(m.get("title")));
                    s.put("fields", f);
                    out.add(s);
                }
            }
        }
        return out;
    }

    /**
     * Secciones escritas a mano, una por línea: «Título: campo1, campo2». Las líneas vacías se ignoran.
     */
    public static List<Map<String, Object>> parseSectionsText(String text) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (text == null) return out;
        for (String line : text.split("\\R")) {
            String l = line.trim();
            if (l.isEmpty()) continue;
            int colon = l.indexOf(':');
            String title = colon >= 0 ? l.substring(0, colon).trim() : "";
            List<String> f = strList(colon >= 0 ? l.substring(colon + 1) : l);
            if (f.isEmpty()) continue;
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("title", title);
            s.put("fields", f);
            out.add(s);
        }
        return out;
    }

    /** Inverso de {@link #parseSectionsText(String)}, para mostrar en el formulario de configuración. */
    public String sectionsText() {
        StringBuilder sb = new StringBuilder();
        for (Map<String, Object> s : sections) {
            if (sb.length() > 0) sb.append('\n');
            String t = str(s.get("title"));
            sb.append(t.isEmpty() ? "Datos" : t).append(": ").append(String.join(", ", strList(s.get("fields"))));
        }
        return sb.toString();
    }

    /** Etiquetas escritas a mano, una por línea: «valor = Etiqueta». */
    public static Map<String, String> parseLabelsText(String text) {
        Map<String, String> out = new LinkedHashMap<>();
        if (text == null) return out;
        for (String line : text.split("\\R")) {
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String k = line.substring(0, eq).trim();
            String v = line.substring(eq + 1).trim();
            if (!k.isEmpty() && !v.isEmpty()) out.put(k, v);
        }
        return out;
    }

    public String labelsText() {
        StringBuilder sb = new StringBuilder();
        labels.forEach((k, v) -> {
            if (sb.length() > 0) sb.append('\n');
            sb.append(k).append(" = ").append(v);
        });
        return sb.toString();
    }
}
