package io.blocktics.apps.cms.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import io.blocktics.apps.cms.domain.VisibilityWindow;

import java.util.*;

@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class PageLayoutDto {

    private String template = "standard";
    private Integer mainRatio = 67;
    private Integer sidebarRatio = 33;
    private String containerWidth = "boxed"; // "boxed", "wide", "fluid"
    private String columnSplit = "67-33"; // "50-50", "67-33", "75-25", "80-20", "100-0", "custom"
    private Map<String, List<LayoutItemDto>> zones = new LinkedHashMap<>();
    private List<LayoutSectionDto> sections = new ArrayList<>();

    public PageLayoutDto() {
        zones.put("hero", new ArrayList<>());
        zones.put("main", new ArrayList<>());
        zones.put("sidebar", new ArrayList<>());
        zones.put("footer", new ArrayList<>());
    }

    public String getTemplate() {
        return template;
    }

    public void setTemplate(String template) {
        this.template = template;
    }

    public Integer getMainRatio() {
        return mainRatio != null ? mainRatio : 67;
    }

    public void setMainRatio(Integer mainRatio) {
        this.mainRatio = mainRatio;
    }

    public Integer getSidebarRatio() {
        return sidebarRatio != null ? sidebarRatio : (100 - getMainRatio());
    }

    public void setSidebarRatio(Integer sidebarRatio) {
        this.sidebarRatio = sidebarRatio;
    }

    public String getContainerWidth() {
        return containerWidth != null ? containerWidth : "boxed";
    }

    public void setContainerWidth(String containerWidth) {
        this.containerWidth = containerWidth;
    }

    public String getColumnSplit() {
        return columnSplit != null ? columnSplit : "67-33";
    }

    public void setColumnSplit(String columnSplit) {
        this.columnSplit = columnSplit;
    }

    public Map<String, List<LayoutItemDto>> getZones() {
        return zones;
    }

    public void setZones(Map<String, List<LayoutItemDto>> zones) {
        this.zones = zones != null ? zones : new LinkedHashMap<>();
    }

    public List<LayoutSectionDto> getSections() {
        return sections;
    }

    public void setSections(List<LayoutSectionDto> sections) {
        this.sections = sections != null ? sections : new ArrayList<>();
    }

    public boolean hasSections() {
        return sections != null && !sections.isEmpty();
    }

    /**
     * Devuelve la lista normalizada de secciones. Si la página usa el formato moderno
     * ({@code sections}), las devuelve directamente; si usa el formato legado ({@code zones}),
     * convierte automáticamente hero, main+sidebar y footer en secciones equivalentes.
     */
    public List<LayoutSectionDto> resolvedSections() {
        if (hasSections()) {
            List<LayoutSectionDto> normalized = new ArrayList<>();
            int idx = 1;
            for (LayoutSectionDto sec : sections) {
                if (sec == null) continue;
                if (sec.getId() == null || sec.getId().isBlank()) {
                    sec.setId("sec-" + idx);
                }
                sec.ensureSlots();
                normalized.add(sec);
                idx++;
            }
            return normalized;
        }

        List<LayoutSectionDto> converted = new ArrayList<>();
        if (zones == null || zones.isEmpty()) {
            return converted;
        }

        String defaultContentWidth = switch (getContainerWidth().toLowerCase()) {
            case "fluid", "full" -> "full";
            case "wide" -> "wide";
            case "narrow" -> "narrow";
            default -> "boxed";
        };

        List<LayoutItemDto> hero = zones.getOrDefault("hero", List.of());
        if (hero != null && !hero.isEmpty()) {
            LayoutSectionDto heroSec = new LayoutSectionDto();
            heroSec.setId("sec-hero");
            heroSec.setName("Cabecera / Hero");
            heroSec.setWidth("full");
            heroSec.setContentWidth(defaultContentWidth);
            heroSec.setColumns("100");
            heroSec.setPaddingY("md");
            heroSec.setSlots(new ArrayList<>(List.of(new ArrayList<>(hero))));
            converted.add(heroSec);
        }

        List<LayoutItemDto> main = zones.getOrDefault("main", List.of());
        List<LayoutItemDto> sidebar = zones.getOrDefault("sidebar", List.of());
        boolean hasMain = main != null && !main.isEmpty();
        boolean hasSidebar = sidebar != null && !sidebar.isEmpty();
        if (hasMain || hasSidebar) {
            LayoutSectionDto bodySec = new LayoutSectionDto();
            bodySec.setId("sec-main");
            bodySec.setName("Contenido Principal");
            bodySec.setWidth("full");
            bodySec.setContentWidth(defaultContentWidth);
            bodySec.setPaddingY("md");
            if (hasSidebar) {
                int ratio = getMainRatio();
                String cols = ratio <= 55 ? "50-50" : (ratio >= 72 ? "75-25" : "67-33");
                bodySec.setColumns(cols);
                List<List<LayoutItemDto>> slots = new ArrayList<>();
                slots.add(new ArrayList<>(main != null ? main : List.of()));
                slots.add(new ArrayList<>(sidebar));
                bodySec.setSlots(slots);
            } else {
                bodySec.setColumns("100");
                bodySec.setSlots(new ArrayList<>(List.of(new ArrayList<>(main))));
            }
            converted.add(bodySec);
        }

        List<LayoutItemDto> footer = zones.getOrDefault("footer", List.of());
        if (footer != null && !footer.isEmpty()) {
            LayoutSectionDto footerSec = new LayoutSectionDto();
            footerSec.setId("sec-footer");
            footerSec.setName("Cierre");
            footerSec.setWidth("full");
            footerSec.setContentWidth(defaultContentWidth);
            footerSec.setColumns("100");
            footerSec.setPaddingY("md");
            footerSec.setSlots(new ArrayList<>(List.of(new ArrayList<>(footer))));
            converted.add(footerSec);
        }

        return converted;
    }

    public Set<UUID> collectAllContentIds() {
        Set<UUID> ids = new LinkedHashSet<>();
        if (sections != null) {
            for (LayoutSectionDto section : sections) {
                if (section != null) {
                    section.allSlots().forEach(slot -> collectFromItems(slot, ids));
                }
            }
        }
        if (zones != null) {
            for (List<LayoutItemDto> items : zones.values()) {
                collectFromItems(items, ids);
            }
        }
        return ids;
    }

    private static void collectFromItems(List<LayoutItemDto> items, Set<UUID> ids) {
        if (items == null) return;
        for (LayoutItemDto item : items) {
            if (item != null && item.getId() != null && "content".equalsIgnoreCase(item.getType())) {
                ids.add(item.getId());
            }
        }
    }

    /** Columnas con sus bloques: lo que comparten una sección y una fila. */
    public abstract static class ColumnGridDto {
        public static final int MAX_COLUMNS = 6;
        public static final int MIN_COLUMN_WIDTH = 10;

        private String columns = "100";          // porcentajes por columna: "100" | "50-50" | "67-33" | "38-62" | "20-50-30" ...
        private List<List<LayoutItemDto>> slots = new ArrayList<>(List.of(new ArrayList<>()));

        public int columnCount() {
            return columnWidths(getColumns()).size();
        }

        public void ensureSlots() {
            if (slots == null) {
                slots = new ArrayList<>();
            }
            int expected = columnCount();
            while (slots.size() < expected) {
                slots.add(new ArrayList<>());
            }
        }

        public String gridTemplateClass() {
            return switch (getColumns()) {
                case "50-50" -> "grid grid-cols-1 lg:grid-cols-2";
                case "67-33", "33-67", "75-25", "25-75" -> "grid grid-cols-1 lg:grid-cols-12";
                case "33-33-33" -> "grid grid-cols-1 md:grid-cols-3";
                case "25-25-25-25" -> "grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4";
                case "100" -> "grid grid-cols-1";
                default -> "grid bt-cols-custom bt-cols-" + columnCount();
            };
        }

        /** Anchos libres como variable CSS; vacío en las distribuciones que ya resuelven sus clases. */
        public String gridStyle() {
            if (!gridTemplateClass().contains("bt-cols-custom")) return "";
            StringBuilder css = new StringBuilder("--bt-cols:");
            for (int width : columnWidths(getColumns())) {
                css.append(" minmax(0, ").append(width).append("fr)");
            }
            return css.append(';').toString();
        }

        public String slotColSpanClass(int index) {
            return switch (getColumns()) {
                case "67-33" -> index == 0 ? "lg:col-span-8" : "lg:col-span-4";
                case "33-67" -> index == 0 ? "lg:col-span-4" : "lg:col-span-8";
                case "75-25" -> index == 0 ? "lg:col-span-9" : "lg:col-span-3";
                case "25-75" -> index == 0 ? "lg:col-span-3" : "lg:col-span-9";
                default -> "";
            };
        }

        public String getColumns() {
            return columnWidths(columns).isEmpty() ? "100" : columns;
        }

        /**
         * Anchos en porcentaje de "a-b-c". Lista vacía si no es válido: de 1 a {@link #MAX_COLUMNS} columnas,
         * cada una de al menos {@link #MIN_COLUMN_WIDTH}, que sumen cerca de 100 (33-33-33 suma 99).
         */
        private static List<Integer> columnWidths(String value) {
            if (value == null || !value.matches("\\d{2,3}(-\\d{2,3}){0," + (MAX_COLUMNS - 1) + "}")) return List.of();
            List<Integer> widths = Arrays.stream(value.split("-")).map(Integer::valueOf).toList();
            int total = widths.stream().mapToInt(Integer::intValue).sum();
            boolean valid = total >= 95 && total <= 105 && widths.stream().allMatch(w -> w >= MIN_COLUMN_WIDTH);
            return valid ? widths : List.of();
        }

        public void setColumns(String columns) {
            this.columns = columns;
        }

        public List<List<LayoutItemDto>> getSlots() {
            return slots;
        }

        public void setSlots(List<List<LayoutItemDto>> slots) {
            this.slots = slots != null ? slots : new ArrayList<>();
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class LayoutSectionDto extends ColumnGridDto {
        private String id;
        private String name = "Sección";
        private String width = "full";           // "full" (lado a lado) | "contained"
        private String contentWidth = "boxed";   // "narrow" | "boxed" | "wide" | "full"
        private String paddingY = "md";          // "none" | "sm" | "md" | "lg" | "xl"
        private String gap = "md";               // "sm" | "md" | "lg"
        private String cardChrome = "inherit";   // "inherit" | "transparent" | "card"
        private String visibleFrom;              // vigencia (RULE-CONTENT-007): "2027-12-01"; nulo = sin límite
        private String visibleUntil;
        private Boolean visibleYearly;
        private SectionBackgroundDto background = new SectionBackgroundDto();
        private List<List<LayoutRowDto>> rows;   // filas por columna, en el orden de slots; nulo = ninguna columna dividida

        /** @throws IllegalArgumentException si las fechas no son válidas */
        public VisibilityWindow validatedWindow() {
            return VisibilityWindow.parse(visibleFrom, visibleUntil, Boolean.TRUE.equals(visibleYearly));
        }

        /** Con fechas ilegibles la sección se muestra: un dato malo no debe vaciar la página. */
        public VisibilityWindow visibilityWindow() {
            try {
                return validatedWindow();
            } catch (IllegalArgumentException e) {
                return VisibilityWindow.ALWAYS;
            }
        }

        public boolean isFullWidth() {
            return !"contained".equalsIgnoreCase(getWidth());
        }

        public String contentMaxWidthClass() {
            return switch (getContentWidth()) {
                case "narrow" -> "max-w-4xl";
                case "wide" -> "max-w-7xl";
                case "full" -> "max-w-full";
                default -> "max-w-6xl";
            };
        }

        public String contentPaddingXClass() {
            return "full".equals(getContentWidth()) ? "" : "px-4 sm:px-6 lg:px-8";
        }

        public String paddingYClass() {
            return switch (getPaddingY()) {
                case "none" -> "py-0";
                case "sm" -> "py-6";
                case "lg" -> "py-16";
                case "xl" -> "py-24";
                default -> "py-10";
            };
        }

        public String gapClass() {
            return switch (getGap()) {
                case "sm" -> "gap-4";
                case "lg" -> "gap-10";
                default -> "gap-6";
            };
        }

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getName() {
            return name != null && !name.isBlank() ? name : "Sección";
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getWidth() {
            return "contained".equalsIgnoreCase(width) ? "contained" : "full";
        }

        public void setWidth(String width) {
            this.width = width;
        }

        public String getContentWidth() {
            if (contentWidth == null) return "boxed";
            return switch (contentWidth.toLowerCase()) {
                case "narrow", "wide", "full" -> contentWidth.toLowerCase();
                default -> "boxed";
            };
        }

        public void setContentWidth(String contentWidth) {
            this.contentWidth = contentWidth;
        }

        public String getPaddingY() {
            if (paddingY == null) return "md";
            return switch (paddingY.toLowerCase()) {
                case "none", "sm", "lg", "xl" -> paddingY.toLowerCase();
                default -> "md";
            };
        }

        public void setPaddingY(String paddingY) {
            this.paddingY = paddingY;
        }

        public String getGap() {
            if (gap == null) return "md";
            return switch (gap.toLowerCase()) {
                case "sm", "lg" -> gap.toLowerCase();
                default -> "md";
            };
        }

        public void setGap(String gap) {
            this.gap = gap;
        }

        public String getCardChrome() {
            if (cardChrome == null) return "inherit";
            return switch (cardChrome.toLowerCase()) {
                case "transparent", "card" -> cardChrome.toLowerCase();
                default -> "inherit";
            };
        }

        public void setCardChrome(String cardChrome) {
            this.cardChrome = cardChrome;
        }

        public String getVisibleFrom() { return visibleFrom; }
        public void setVisibleFrom(String visibleFrom) { this.visibleFrom = visibleFrom; }

        public String getVisibleUntil() { return visibleUntil; }
        public void setVisibleUntil(String visibleUntil) { this.visibleUntil = visibleUntil; }

        public Boolean getVisibleYearly() { return visibleYearly; }
        public void setVisibleYearly(Boolean visibleYearly) { this.visibleYearly = visibleYearly; }

        public SectionBackgroundDto getBackground() {
            if (background == null) {
                background = new SectionBackgroundDto();
            }
            return background;
        }

        public void setBackground(SectionBackgroundDto background) {
            this.background = background != null ? background : new SectionBackgroundDto();
        }

        public List<List<LayoutRowDto>> getRows() {
            return rows;
        }

        public void setRows(List<List<LayoutRowDto>> rows) {
            this.rows = rows;
        }

        /** Filas de una columna; vacía si la columna no está dividida y sus bloques están en {@code slots}. */
        public List<LayoutRowDto> rowsOf(int column) {
            if (rows == null || column >= rows.size() || rows.get(column) == null) return List.of();
            return rows.get(column).stream().filter(Objects::nonNull).toList();
        }

        /** Todas las listas de bloques de la sección, también las que están dentro de filas. */
        public List<List<LayoutItemDto>> allSlots() {
            List<List<LayoutItemDto>> all = new ArrayList<>();
            if (getSlots() != null) all.addAll(getSlots());
            if (rows != null) {
                for (int column = 0; column < rows.size(); column++) {
                    rowsOf(column).forEach(row -> all.addAll(row.getSlots()));
                }
            }
            return all;
        }
    }

    /**
     * Fila dentro de una columna, con sus propias columnas. No admite más filas dentro: un solo nivel
     * mantiene legible la página en el celular.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class LayoutRowDto extends ColumnGridDto {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class SectionBackgroundDto {
        private String type = "transparent"; // "transparent" | "solid" | "gradient" | "gradient-animated" | "image"
        private String color = "#ffffff";
        private String gradientFrom = "#4f46e5";
        private String gradientVia = "#7c3aed";
        private String gradientTo = "#06b6d4";
        private String gradientDirection = "135deg"; // "135deg" | "90deg" | "180deg" | "radial"
        private String gradientSpeed = "slow";       // "slow" | "normal" | "fast"
        private String imageUrl = "";
        private String overlayColor = "#0f172a";
        private Integer overlayOpacity = 45;
        private String textTone = "auto";            // "auto" | "dark" | "light"

        public String getType() {
            if (type == null) return "transparent";
            return switch (type.toLowerCase()) {
                case "solid", "gradient", "gradient-animated", "image" -> type.toLowerCase();
                default -> "transparent";
            };
        }

        public void setType(String type) {
            this.type = type;
        }

        public String getColor() {
            return sanitizeColor(color, "#ffffff");
        }

        public void setColor(String color) {
            this.color = color;
        }

        public String getGradientFrom() {
            return sanitizeColor(gradientFrom, "#4f46e5");
        }

        public void setGradientFrom(String gradientFrom) {
            this.gradientFrom = gradientFrom;
        }

        public String getGradientVia() {
            return sanitizeColor(gradientVia, "#7c3aed");
        }

        public void setGradientVia(String gradientVia) {
            this.gradientVia = gradientVia;
        }

        public String getGradientTo() {
            return sanitizeColor(gradientTo, "#06b6d4");
        }

        public void setGradientTo(String gradientTo) {
            this.gradientTo = gradientTo;
        }

        public String getGradientDirection() {
            if (gradientDirection == null) return "135deg";
            return switch (gradientDirection.toLowerCase()) {
                case "90deg", "180deg", "radial" -> gradientDirection.toLowerCase();
                default -> "135deg";
            };
        }

        public void setGradientDirection(String gradientDirection) {
            this.gradientDirection = gradientDirection;
        }

        public String getGradientSpeed() {
            if (gradientSpeed == null) return "slow";
            return switch (gradientSpeed.toLowerCase()) {
                case "normal", "fast" -> gradientSpeed.toLowerCase();
                default -> "slow";
            };
        }

        public void setGradientSpeed(String gradientSpeed) {
            this.gradientSpeed = gradientSpeed;
        }

        public String getImageUrl() {
            return sanitizeImageUrl(imageUrl);
        }

        public void setImageUrl(String imageUrl) {
            this.imageUrl = imageUrl;
        }

        public String getOverlayColor() {
            return sanitizeColor(overlayColor, "#0f172a");
        }

        public void setOverlayColor(String overlayColor) {
            this.overlayColor = overlayColor;
        }

        public Integer getOverlayOpacity() {
            int val = overlayOpacity != null ? overlayOpacity : 45;
            return Math.max(0, Math.min(95, val));
        }

        public void setOverlayOpacity(Integer overlayOpacity) {
            this.overlayOpacity = overlayOpacity;
        }

        public String getTextTone() {
            if (textTone == null) return "auto";
            return switch (textTone.toLowerCase()) {
                case "light", "dark" -> textTone.toLowerCase();
                default -> "auto";
            };
        }

        public void setTextTone(String textTone) {
            this.textTone = textTone;
        }

        public boolean isAnimatedGradient() {
            return "gradient-animated".equals(getType());
        }

        public boolean hasOverlay() {
            return "image".equals(getType()) && !getImageUrl().isEmpty() && getOverlayOpacity() > 0;
        }

        public String overlayCssStyle() {
            double alpha = getOverlayOpacity() / 100.0;
            return String.format(Locale.US, "background-color: %s; opacity: %.2f;", cssColor(getOverlayColor()), alpha);
        }

        public String gradientCssImage() {
            if ("radial".equals(getGradientDirection())) {
                return String.format("radial-gradient(circle at 20%% 20%%, %s 0%%, %s 50%%, %s 100%%)",
                        cssColor(getGradientFrom()), cssColor(getGradientVia()), cssColor(getGradientTo()));
            }
            return String.format("linear-gradient(%s, %s 0%%, %s 50%%, %s 100%%)",
                    getGradientDirection(), cssColor(getGradientFrom()), cssColor(getGradientVia()), cssColor(getGradientTo()));
        }

        public String gradientSpeedDuration() {
            return switch (getGradientSpeed()) {
                case "fast" -> "6s";
                case "normal" -> "12s";
                default -> "20s";
            };
        }

        public String inlineBackgroundStyle() {
            return switch (getType()) {
                case "solid" -> "background-color: " + cssColor(getColor()) + ";";
                case "gradient" -> "background-image: " + gradientCssImage() + "; background-size: cover;";
                case "gradient-animated" -> "background-image: " + gradientCssImage()
                        + "; background-size: 300% 300%; animation: btGradientFlow " + gradientSpeedDuration() + " ease infinite;";
                case "image" -> {
                    String safeUrl = getImageUrl();
                    yield safeUrl.isEmpty()
                            ? "background-color: " + cssColor(getColor()) + ";"
                            : "background-image: url('" + safeUrl + "'); background-size: cover; background-position: center;";
                }
                default -> "";
            };
        }

        public String textToneClass() {
            return switch (getTextTone()) {
                case "light" -> "bt-tone-light text-white";
                case "dark" -> "bt-tone-dark text-slate-900";
                default -> "";
            };
        }

        /**
         * Colores del tema que una sección puede usar por nombre (ADR-0056, fase 2). Se guardan como
         * nombre ("primary") y se pintan con la variable CSS del sitio, así que siguen al tema si cambia.
         */
        public static final Map<String, String> THEME_COLOR_VARS = Map.of(
                "white", "#ffffff",
                "surface", "var(--bt-surface)",
                "primary-soft", "var(--bt-primary-soft)",
                "primary", "var(--bt-primary)",
                "primary-dark", "var(--bt-primary-dark)",
                "accent", "var(--bt-accent)",
                "text", "var(--bt-text)",
                "deep", "var(--bt-deep)"
        );

        /** Hex de 6 dígitos o nombre de color del tema; cualquier otra cosa cae al valor por defecto. */
        private static String sanitizeColor(String val, String fallback) {
            if (val == null) return fallback;
            String v = val.trim();
            if (v.matches("^#[0-9a-fA-F]{6}$")) return v;
            String token = v.toLowerCase(Locale.ROOT);
            return THEME_COLOR_VARS.containsKey(token) ? token : fallback;
        }

        /** Valor CSS de un color ya saneado: el hex tal cual o la variable del tema. */
        public static String cssColor(String sanitized) {
            return THEME_COLOR_VARS.getOrDefault(sanitized, sanitized);
        }

        private static String sanitizeImageUrl(String val) {
            if (val == null || val.isBlank()) return "";
            String trimmed = val.trim();
            if (!(trimmed.startsWith("/") || trimmed.startsWith("https://") || trimmed.startsWith("http://"))) {
                return "";
            }
            if (trimmed.contains("'") || trimmed.contains("\"") || trimmed.contains("(") || trimmed.contains(")")
                    || trimmed.contains(";") || trimmed.contains("\n") || trimmed.contains("\r")) {
                return "";
            }
            return trimmed;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class LayoutItemDto {
        private UUID id;
        private String type = "content"; // "content", "widget"
        private String title;
        private String category;
        private String widgetCode;       // ej: "site-nav", "breadcrumbs-header", "hero-banner", "site-footer", "contact-cta", "content-list"
        private UUID displayTemplateId;  // ADT opcional (si es null usa el default del widget)
        private Map<String, Object> config;

        public LayoutItemDto() {}

        public LayoutItemDto(UUID id, String type, String title, String category) {
            this.id = id;
            this.type = type != null ? type : "content";
            this.title = title;
            this.category = category;
        }

        public boolean isWidget() {
            return "widget".equalsIgnoreCase(type) && widgetCode != null && !widgetCode.isBlank();
        }

        public UUID getId() {
            return id;
        }

        public void setId(UUID id) {
            this.id = id;
        }

        public String getType() {
            return type;
        }

        public void setType(String type) {
            this.type = type;
        }

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }

        public String getCategory() {
            return category;
        }

        public void setCategory(String category) {
            this.category = category;
        }

        public String getWidgetCode() {
            return widgetCode;
        }

        public void setWidgetCode(String widgetCode) {
            this.widgetCode = widgetCode;
        }

        public UUID getDisplayTemplateId() {
            return displayTemplateId;
        }

        public void setDisplayTemplateId(UUID displayTemplateId) {
            this.displayTemplateId = displayTemplateId;
        }

        public Map<String, Object> getConfig() {
            return config;
        }

        public void setConfig(Map<String, Object> config) {
            this.config = config;
        }
    }
}
