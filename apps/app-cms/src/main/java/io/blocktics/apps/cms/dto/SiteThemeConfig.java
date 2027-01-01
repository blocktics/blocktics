package io.blocktics.apps.cms.dto;

import io.blocktics.apps.cms.domain.Site;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Configuración completa de diseño, layout, marca y fondos (sólido, degradado fijo o degradado dinámico)
 * de un Sitio, almacenada en {@code site.config["theme"]} sin necesidad de crear themes JAR.
 */
public record SiteThemeConfig(
        String preset,
        String label,
        // Paleta
        String primaryColor,
        String primaryDark,
        String primarySoft,
        String accentColor,
        String surfaceColor,
        String textColor,
        // Fondo (sólido | gradient-fixed | gradient-animated | cyber-grid)
        String bgType,
        String bgGradientFrom,
        String bgGradientVia,
        String bgGradientTo,
        String bgGradientDirection, // 135deg | 90deg | 180deg | radial
        String bgGradientSpeed,     // slow | normal | fast
        // Tipografía
        String headingFont,
        String bodyFont,
        // Identidad / Logo
        String logoUrl,
        String faviconUrl,      // vacío = /favicon.ico, que el navegador pide solo
        boolean showSiteNameWithLogo,
        String headerCtaLabel,
        String headerCtaUrl,
        // Cabecera y Navegación
        String headerLayout,    // classic | centered | split-cta | floating | sidebar-left
        String headerStyle,     // glass | solid | dark | brand
        boolean headerSticky,
        String headerHeight,    // compact | normal | tall
        String headerScroll,    // full | compact | logo: qué queda al bajar; solo con floating y headerSticky
        // Cuerpo y Contenedor
        String containerWidth,  // narrow | boxed | wide | full
        String sectionSpacing,  // compact | normal | spacious
        String cardStyle,       // elevated | bordered | glass | spotlight | flat
        String borderRadius,    // none | md | xl | 3xl
        // Pie de Página
        String footerLayout,    // columns-3 | minimal-bar | centered | cta-band
        String footerTone,      // dark | light | brand
        // CSS adicional puntual
        String customCss,
        // Área privada: site (mismo diseño que el sitio público) | app (aplicación de trabajo con menú lateral)
        String privateLayout,
        // Modo de color: light | dark | system (esquema inicial) + botón para que el visitante lo cambie
        String colorScheme,
        boolean colorSchemeToggle,
        String darkSurfaceColor,   // fondo de página en modo oscuro
        String darkCardColor,      // fondo de tarjetas, cabecera y paneles en modo oscuro
        String darkTextColor,      // texto principal en modo oscuro
        // Botón secundario de la cabecera (p. ej. «Iniciar sesión» junto a «Registrarse»)
        String headerSecondaryCtaLabel,
        String headerSecondaryCtaUrl,
        // Selector de idioma en la cabecera (solo se pinta si el sitio tiene más de un idioma)
        boolean showLocaleSwitcher,
        String darkLogoUrl         // logo en blanco, para fondos oscuros (vacío = no hay)
) {

    /** Valores admitidos por campo enumerado; los usa {@link #fromMap} y {@link #validate}. */
    public static final Map<String, List<String>> ALLOWED_VALUES = Map.ofEntries(
            Map.entry("bgType", List.of("solid", "gradient-fixed", "gradient-animated", "cyber-grid")),
            Map.entry("bgGradientDirection", List.of("135deg", "90deg", "180deg", "radial")),
            Map.entry("bgGradientSpeed", List.of("slow", "normal", "fast")),
            Map.entry("headerLayout", List.of("classic", "centered", "split-cta", "floating", "sidebar-left")),
            Map.entry("headerStyle", List.of("glass", "solid", "dark", "brand")),
            Map.entry("headerHeight", List.of("compact", "normal", "tall")),
            Map.entry("headerScroll", List.of("full", "compact", "logo")),
            Map.entry("containerWidth", List.of("narrow", "boxed", "wide", "full")),
            Map.entry("sectionSpacing", List.of("compact", "normal", "spacious")),
            Map.entry("cardStyle", List.of("elevated", "bordered", "glass", "spotlight", "flat")),
            Map.entry("borderRadius", List.of("none", "md", "xl", "3xl")),
            Map.entry("footerLayout", List.of("columns-3", "minimal-bar", "centered", "cta-band")),
            Map.entry("footerTone", List.of("dark", "light", "brand")),
            Map.entry("privateLayout", List.of("site", "app")),
            Map.entry("colorScheme", List.of("light", "dark", "system"))
    );

    public static final List<String> PRESET_NAMES = List.of(
            "modern-indigo", "clinical-teal", "corporate-gold", "academic-royal",
            "rose-boutique", "emerald-fresh", "midnight-violet", "warm-terracotta", "cyber-obsidian");

    private static final List<String> COLOR_KEYS = List.of(
            "primaryColor", "primaryDark", "primarySoft", "accentColor", "surfaceColor", "textColor",
            "bgGradientFrom", "bgGradientVia", "bgGradientTo", "darkSurfaceColor", "darkCardColor", "darkTextColor");

    private static final List<String> FREE_KEYS = List.of(
            "label", "headingFont", "bodyFont", "logoUrl", "darkLogoUrl", "faviconUrl", "showSiteNameWithLogo", "headerCtaLabel", "headerCtaUrl",
            "headerSticky", "customCss", "colorSchemeToggle", "headerSecondaryCtaLabel", "headerSecondaryCtaUrl",
            "showLocaleSwitcher");

    public static List<SiteThemeConfig> allPresets() {
        return List.of(
                presetOf("modern-indigo"),
                presetOf("clinical-teal"),
                presetOf("corporate-gold"),
                presetOf("academic-royal"),
                presetOf("rose-boutique"),
                presetOf("emerald-fresh"),
                presetOf("midnight-violet"),
                presetOf("warm-terracotta"),
                presetOf("cyber-obsidian")
        );
    }

    public static SiteThemeConfig presetOf(String presetName) {
        String key = presetName != null ? presetName.trim().toLowerCase() : "modern-indigo";
        return switch (key) {
            case "clinical-teal" -> base("clinical-teal", "Clinical Teal", "#0d9488", "#115e59", "#f0fdfa", "#0ea5e9", "#f8fafc", "#0f172a", "Plus Jakarta Sans", "Inter", "split-cta", "glass", "columns-3", "light");
            case "corporate-gold" -> base("corporate-gold", "Corporate Gold", "#1e293b", "#0f172a", "#fefce8", "#d97706", "#fafaf9", "#0f172a", "Playfair Display", "Inter", "classic", "solid", "columns-3", "dark");
            case "academic-royal" -> base("academic-royal", "Academic Royal", "#1d4ed8", "#1e3a8a", "#eff6ff", "#7c3aed", "#f8fafc", "#0f172a", "Merriweather", "Source Sans 3", "classic", "solid", "columns-3", "dark");
            case "rose-boutique" -> base("rose-boutique", "Rose Boutique", "#e11d48", "#9f1239", "#fff1f2", "#f59e0b", "#fffbfb", "#1f2937", "Playfair Display", "Inter", "centered", "glass", "centered", "light");
            case "emerald-fresh" -> base("emerald-fresh", "Emerald Fresh", "#059669", "#065f46", "#ecfdf5", "#14b8a6", "#f8fafc", "#0f172a", "Outfit", "DM Sans", "split-cta", "glass", "cta-band", "dark");
            case "midnight-violet" -> base("midnight-violet", "Midnight Violet", "#7c3aed", "#4c1d95", "#f5f3ff", "#ec4899", "#f8fafc", "#0f172a", "Space Grotesk", "Inter", "split-cta", "dark", "cta-band", "dark");
            case "warm-terracotta" -> base("warm-terracotta", "Warm Terracotta", "#c2410c", "#7c2d12", "#fff7ed", "#eab308", "#fafaf9", "#1c1917", "Outfit", "DM Sans", "centered", "solid", "columns-3", "dark");
            case "cyber-obsidian" -> new SiteThemeConfig(
                    "cyber-obsidian", "Cyber Obsidian",
                    "#06b6d4", "#0e7490", "#ecfeff", "#00f2ff", "#f8fafc", "#0f172a",
                    "cyber-grid", "#08090a", "#121414", "#0c1921", "135deg", "slow",
                    "Space Grotesk", "Inter",
                    "", "", true, "", "",
                    "split-cta", "glass", true, "normal", "compact",
                    "wide", "normal", "spotlight", "md",
                    "columns-3", "dark",
                    "",
                    "site",
                    "dark", true, "#08090a", "#121414", "#f1f5f9",
                    "", "",
                    true, ""
            );
            default -> base("modern-indigo", "Modern Indigo", "#4f46e5", "#3730a3", "#eef2ff", "#06b6d4", "#f8fafc", "#0f172a", "Plus Jakarta Sans", "Inter", "split-cta", "glass", "columns-3", "dark");
        };
    }

    private static SiteThemeConfig base(String preset, String label, String primary, String dark, String soft,
                                        String accent, String surface, String text,
                                        String headingFont, String bodyFont,
                                        String headerLayout, String headerStyle,
                                        String footerLayout, String footerTone) {
        return new SiteThemeConfig(
                preset, label,
                primary, dark, soft, accent, surface, text,
                "solid", soft, surface, tintHex(accent, 0.88), "135deg", "slow",
                headingFont, bodyFont,
                "", "", true, "", "",
                headerLayout, headerStyle, true, "normal", "compact",
                "boxed", "normal", "elevated", "xl",
                footerLayout, footerTone,
                "",
                "site",
                "light", false, "#0b1120", "#111827", "#e5e7eb",
                "", "",
                true, ""
        );
    }

    /** El área privada usa el diseño de aplicación de trabajo (menú lateral, barra con el usuario). */
    public boolean privateApp() {
        return "app".equals(privateLayout);
    }

    /** Helpers para clases Tailwind y CSS en page-view.html */
    public String containerMaxWidthClass() {
        return switch (containerWidth) {
            case "narrow" -> "max-w-4xl";
            case "wide" -> "max-w-7xl";
            case "full" -> "max-w-full";
            default -> "max-w-6xl";
        };
    }

    public String sectionSpacingClass() {
        return switch (sectionSpacing) {
            case "compact" -> "py-5 space-y-5";
            case "spacious" -> "py-14 space-y-14";
            default -> "py-8 space-y-10";
        };
    }

    public String headerHeightClass() {
        return switch (headerHeight) {
            case "compact" -> "min-h-14 py-2";
            case "tall" -> "min-h-20 py-4";
            default -> "min-h-16 py-3";
        };
    }

    public String radiusCssValue() {
        return switch (borderRadius) {
            case "none" -> "0px";
            case "md" -> "0.5rem";
            case "3xl" -> "1.5rem";
            default -> "1rem";
        };
    }

    public String gradientCssImage() {
        if ("radial".equals(bgGradientDirection)) {
            return String.format("radial-gradient(circle at 20%% 20%%, %s 0%%, %s 50%%, %s 100%%)",
                    bgGradientFrom, bgGradientVia, bgGradientTo);
        }
        return String.format("linear-gradient(%s, %s 0%%, %s 50%%, %s 100%%)",
                bgGradientDirection, bgGradientFrom, bgGradientVia, bgGradientTo);
    }

    public String gradientSpeedDuration() {
        return switch (bgGradientSpeed) {
            case "fast" -> "6s";
            case "normal" -> "12s";
            default -> "20s";
        };
    }

    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("preset", preset);
        map.put("primaryColor", primaryColor);
        map.put("primaryDark", primaryDark);
        map.put("primarySoft", primarySoft);
        map.put("accentColor", accentColor);
        map.put("surfaceColor", surfaceColor);
        map.put("textColor", textColor);
        map.put("bgType", bgType);
        map.put("bgGradientFrom", bgGradientFrom);
        map.put("bgGradientVia", bgGradientVia);
        map.put("bgGradientTo", bgGradientTo);
        map.put("bgGradientDirection", bgGradientDirection);
        map.put("bgGradientSpeed", bgGradientSpeed);
        map.put("headingFont", headingFont);
        map.put("bodyFont", bodyFont);
        map.put("logoUrl", logoUrl);
        map.put("faviconUrl", faviconUrl);
        map.put("showSiteNameWithLogo", showSiteNameWithLogo);
        map.put("headerCtaLabel", headerCtaLabel);
        map.put("headerCtaUrl", headerCtaUrl);
        map.put("headerLayout", headerLayout);
        map.put("headerStyle", headerStyle);
        map.put("headerSticky", headerSticky);
        map.put("headerHeight", headerHeight);
        map.put("headerScroll", headerScroll);
        map.put("containerWidth", containerWidth);
        map.put("sectionSpacing", sectionSpacing);
        map.put("cardStyle", cardStyle);
        map.put("borderRadius", borderRadius);
        map.put("footerLayout", footerLayout);
        map.put("footerTone", footerTone);
        map.put("customCss", customCss);
        map.put("privateLayout", privateLayout);
        map.put("colorScheme", colorScheme);
        map.put("colorSchemeToggle", colorSchemeToggle);
        map.put("darkSurfaceColor", darkSurfaceColor);
        map.put("darkCardColor", darkCardColor);
        map.put("darkTextColor", darkTextColor);
        map.put("headerSecondaryCtaLabel", headerSecondaryCtaLabel);
        map.put("headerSecondaryCtaUrl", headerSecondaryCtaUrl);
        map.put("showLocaleSwitcher", showLocaleSwitcher);
        map.put("darkLogoUrl", darkLogoUrl);
        return map;
    }

    public static SiteThemeConfig withOverrides(String presetName,
                                                String primaryColor,
                                                String accentColor,
                                                String surfaceColor,
                                                String headerStyle) {
        return mergeOverrides(null, presetName, primaryColor, accentColor, surfaceColor, headerStyle);
    }

    public static SiteThemeConfig mergeOverrides(Map<?, ?> existingTheme,
                                                 String presetName,
                                                 String primaryColor,
                                                 String accentColor,
                                                 String surfaceColor,
                                                 String headerStyle) {
        Map<String, Object> overrides = new LinkedHashMap<>();
        if (existingTheme != null) {
            existingTheme.forEach((k, v) -> {
                if (k != null && v != null) {
                    overrides.put(k.toString(), v);
                }
            });
        }
        if (presetName != null && !presetName.isBlank()) overrides.put("preset", presetName);
        if (primaryColor != null && !primaryColor.isBlank()) overrides.put("primaryColor", primaryColor);
        if (accentColor != null && !accentColor.isBlank()) overrides.put("accentColor", accentColor);
        if (surfaceColor != null && !surfaceColor.isBlank()) overrides.put("surfaceColor", surfaceColor);
        if (headerStyle != null && !headerStyle.isBlank()) overrides.put("headerStyle", headerStyle);
        return fromMap(overrides);
    }

    /**
     * Tema enviado por el Personalizador, que no incluye {@code primaryDark} ni {@code primarySoft}: si el color
     * primario no cambió, conserva los del sitio en lugar de recalcularlos.
     */
    public static SiteThemeConfig fromCustomizer(Map<?, ?> payload, Object currentTheme) {
        Map<String, Object> merged = new LinkedHashMap<>();
        payload.forEach((k, v) -> merged.put(String.valueOf(k), v));
        if (currentTheme instanceof Map<?, ?> current
                && asString(merged.get("primaryColor"), "").equalsIgnoreCase(asString(current.get("primaryColor"), "-"))) {
            for (String key : List.of("primaryDark", "primarySoft")) {
                if (current.get(key) != null) merged.putIfAbsent(key, current.get(key));
            }
        }
        return fromMap(merged);
    }

    public static SiteThemeConfig fromSite(Site site) {
        if (site == null || site.getConfig() == null) {
            return presetOf("modern-indigo");
        }
        Object rawTheme = site.getConfig().get("theme");
        if (!(rawTheme instanceof Map<?, ?> themeMap)) {
            return presetOf("modern-indigo");
        }
        return fromMap(themeMap);
    }

    /** Claves del tema que un sitio puede traducir por idioma ({@code site.config.themeI18n}). */
    public static final List<String> TRANSLATABLE_KEYS = List.of(
            "headerCtaLabel", "headerCtaUrl", "headerSecondaryCtaLabel", "headerSecondaryCtaUrl", "logoUrl");

    /**
     * Tema del sitio en el idioma {@code locale}: aplica sobre el tema base las claves de
     * {@link #TRANSLATABLE_KEYS} declaradas en {@code site.config.themeI18n.<locale>} (locale exacto
     * y, si no hay, idioma base: {@code pt-BR → pt}).
     */
    public static SiteThemeConfig fromSite(Site site, String locale) {
        SiteThemeConfig base = fromSite(site);
        if (site == null || site.getConfig() == null) return base;
        Map<String, Object> overrides = localizedOverrides(site.getConfig().get("themeI18n"), locale);
        if (overrides.isEmpty()) return base;
        Map<String, Object> merged = new LinkedHashMap<>(base.toMap());
        merged.putAll(overrides);
        return fromMap(merged);
    }

    /** Descripción del sitio en {@code locale}: {@code themeI18n.<locale>.siteDescription} o, si falta, la del sitio. */
    public static String siteDescription(Site site, String locale) {
        if (site == null) return null;
        Map<?, ?> values = localizedValues(site.getConfig() != null ? site.getConfig().get("themeI18n") : null, locale);
        Object text = values.get("siteDescription");
        return text != null && !text.toString().isBlank() ? text.toString() : site.getDescription();
    }

    static Map<String, Object> localizedOverrides(Object themeI18n, String locale) {
        Map<?, ?> values = localizedValues(themeI18n, locale);
        Map<String, Object> out = new LinkedHashMap<>();
        for (String key : TRANSLATABLE_KEYS) {
            Object v = values.get(key);
            if (v != null) out.put(key, v.toString());
        }
        return out;
    }

    private static Map<?, ?> localizedValues(Object themeI18n, String locale) {
        if (!(themeI18n instanceof Map<?, ?> byLocale) || locale == null || locale.isBlank()) return Map.of();
        String exact = locale.trim().replace('_', '-');
        int dash = exact.indexOf('-');
        String lang = dash > 0 ? exact.substring(0, dash) : exact;
        Object picked = null;
        for (Map.Entry<?, ?> e : byLocale.entrySet()) {
            if (e.getKey() != null && exact.equalsIgnoreCase(e.getKey().toString().replace('_', '-'))) picked = e.getValue();
        }
        if (picked == null) {
            for (Map.Entry<?, ?> e : byLocale.entrySet()) {
                if (e.getKey() != null && lang.equalsIgnoreCase(e.getKey().toString())) picked = e.getValue();
            }
        }
        return picked instanceof Map<?, ?> values ? values : Map.of();
    }

    public static SiteThemeConfig fromMap(Map<?, ?> m) {
        if (m == null) return presetOf("modern-indigo");
        SiteThemeConfig base = presetOf(asString(m.get("preset"), "modern-indigo"));

        String primary = sanitizeColor(asString(m.get("primaryColor"), base.primaryColor()), base.primaryColor());
        String dark = sanitizeColor(asString(m.get("primaryDark"), null),
                !primary.equalsIgnoreCase(base.primaryColor()) ? darkenHex(primary, 0.72) : base.primaryDark());
        String soft = sanitizeColor(asString(m.get("primarySoft"), null),
                !primary.equalsIgnoreCase(base.primaryColor()) ? tintHex(primary, 0.92) : base.primarySoft());

        return new SiteThemeConfig(
                base.preset(),
                base.label(),
                primary,
                dark,
                soft,
                sanitizeColor(asString(m.get("accentColor"), base.accentColor()), base.accentColor()),
                sanitizeColor(asString(m.get("surfaceColor"), base.surfaceColor()), base.surfaceColor()),
                sanitizeColor(asString(m.get("textColor"), base.textColor()), base.textColor()),
                oneOf(asString(m.get("bgType"), base.bgType()), List.of("solid", "gradient-fixed", "gradient-animated", "cyber-grid"), base.bgType()),
                sanitizeColor(asString(m.get("bgGradientFrom"), base.bgGradientFrom()), base.bgGradientFrom()),
                sanitizeColor(asString(m.get("bgGradientVia"), base.bgGradientVia()), base.bgGradientVia()),
                sanitizeColor(asString(m.get("bgGradientTo"), base.bgGradientTo()), base.bgGradientTo()),
                oneOf(asString(m.get("bgGradientDirection"), base.bgGradientDirection()), List.of("135deg", "90deg", "180deg", "radial"), base.bgGradientDirection()),
                oneOf(asString(m.get("bgGradientSpeed"), base.bgGradientSpeed()), List.of("slow", "normal", "fast"), base.bgGradientSpeed()),
                sanitizeFont(asString(m.get("headingFont"), base.headingFont()), base.headingFont()),
                sanitizeFont(asString(m.get("bodyFont"), base.bodyFont()), base.bodyFont()),
                sanitizeUrl(asString(m.get("logoUrl"), base.logoUrl())),
                sanitizeUrl(asString(m.get("faviconUrl"), base.faviconUrl())),
                asBoolean(m.get("showSiteNameWithLogo"), base.showSiteNameWithLogo()),
                asString(m.get("headerCtaLabel"), base.headerCtaLabel()),
                sanitizeUrl(asString(m.get("headerCtaUrl"), base.headerCtaUrl())),
                oneOf(asString(m.get("headerLayout"), base.headerLayout()), ALLOWED_VALUES.get("headerLayout"), base.headerLayout()),
                oneOf(asString(m.get("headerStyle"), base.headerStyle()), List.of("glass", "solid", "dark", "brand"), base.headerStyle()),
                asBoolean(m.get("headerSticky"), base.headerSticky()),
                oneOf(asString(m.get("headerHeight"), base.headerHeight()), List.of("compact", "normal", "tall"), base.headerHeight()),
                oneOf(asString(m.get("headerScroll"), base.headerScroll()), ALLOWED_VALUES.get("headerScroll"), base.headerScroll()),
                oneOf(asString(m.get("containerWidth"), base.containerWidth()), List.of("narrow", "boxed", "wide", "full"), base.containerWidth()),
                oneOf(asString(m.get("sectionSpacing"), base.sectionSpacing()), List.of("compact", "normal", "spacious"), base.sectionSpacing()),
                oneOf(asString(m.get("cardStyle"), base.cardStyle()), List.of("elevated", "bordered", "glass", "spotlight", "flat"), base.cardStyle()),
                oneOf(asString(m.get("borderRadius"), base.borderRadius()), List.of("none", "md", "xl", "3xl"), base.borderRadius()),
                oneOf(asString(m.get("footerLayout"), base.footerLayout()), List.of("columns-3", "minimal-bar", "centered", "cta-band"), base.footerLayout()),
                oneOf(asString(m.get("footerTone"), base.footerTone()), List.of("dark", "light", "brand"), base.footerTone()),
                sanitizeCss(asString(m.get("customCss"), "")),
                oneOf(asString(m.get("privateLayout"), base.privateLayout()), List.of("site", "app"), base.privateLayout()),
                oneOf(asString(m.get("colorScheme"), base.colorScheme()), ALLOWED_VALUES.get("colorScheme"), base.colorScheme()),
                asBoolean(m.get("colorSchemeToggle"), base.colorSchemeToggle()),
                sanitizeColor(asString(m.get("darkSurfaceColor"), base.darkSurfaceColor()), base.darkSurfaceColor()),
                sanitizeColor(asString(m.get("darkCardColor"), base.darkCardColor()), base.darkCardColor()),
                sanitizeColor(asString(m.get("darkTextColor"), base.darkTextColor()), base.darkTextColor()),
                asString(m.get("headerSecondaryCtaLabel"), base.headerSecondaryCtaLabel()),
                sanitizeUrl(asString(m.get("headerSecondaryCtaUrl"), base.headerSecondaryCtaUrl())),
                asBoolean(m.get("showLocaleSwitcher"), base.showLocaleSwitcher()),
                sanitizeUrl(asString(m.get("darkLogoUrl"), base.darkLogoUrl()))
        );
    }

    /** {@code true} si el sitio permite modo oscuro (esquema inicial oscuro/sistema o botón visible). */
    public boolean darkModeEnabled() {
        return colorSchemeToggle || !"light".equals(colorScheme);
    }

    /**
     * Revisa un tema declarado (p. ej. el {@code theme} de {@code site.json}) y devuelve avisos legibles de lo
     * que {@link #fromMap} ignoraría en silencio: claves desconocidas, valores fuera de lista, colores que no son
     * {@code #rrggbb} o un preset inexistente. No lanza excepciones: el tema se sigue aplicando con los valores
     * por defecto en esos campos.
     */
    public static List<String> validate(Map<?, ?> m) {
        List<String> warnings = new java.util.ArrayList<>();
        if (m == null) return warnings;
        m.forEach((rawKey, rawVal) -> {
            if (rawKey == null) return;
            String key = rawKey.toString();
            String val = rawVal == null ? null : rawVal.toString().trim();
            if ("preset".equals(key)) {
                if (val != null && !val.isEmpty() && !PRESET_NAMES.contains(val.toLowerCase())) {
                    warnings.add("theme.preset '" + val + "' no existe; se usa 'modern-indigo' como base. Válidos: " + PRESET_NAMES);
                }
            } else if (ALLOWED_VALUES.containsKey(key)) {
                List<String> allowed = ALLOWED_VALUES.get(key);
                if (val != null && !val.isEmpty() && !allowed.contains(val.toLowerCase())) {
                    warnings.add("theme." + key + " '" + val + "' no es válido; se ignora. Válidos: " + allowed);
                }
            } else if (COLOR_KEYS.contains(key)) {
                if (val != null && !val.isEmpty() && !val.matches("^#[0-9a-fA-F]{6}$")) {
                    warnings.add("theme." + key + " '" + val + "' no es un color #rrggbb; se ignora.");
                }
            } else if (!FREE_KEYS.contains(key)) {
                warnings.add("theme." + key + " no es una opción conocida del tema; se ignora.");
            }
        });
        return warnings;
    }

    private static String oneOf(String val, List<String> allowed, String fallback) {
        if (val != null && allowed.contains(val.toLowerCase())) {
            return val.toLowerCase();
        }
        return fallback;
    }

    private static String asString(Object val, String fallback) {
        if (val == null) return fallback;
        String s = val.toString().trim();
        return s.isEmpty() ? fallback : s;
    }

    private static boolean asBoolean(Object val, boolean fallback) {
        if (val == null) return fallback;
        if (val instanceof Boolean b) return b;
        return Boolean.parseBoolean(val.toString().trim());
    }

    private static String sanitizeColor(String value, String fallback) {
        return value != null && value.matches("^#[0-9a-fA-F]{6}$") ? value : fallback;
    }

    private static String sanitizeFont(String value, String fallback) {
        return value != null && value.matches("^[a-zA-Z0-9 \\-]{2,50}$") ? value : fallback;
    }

    private static String sanitizeUrl(String value) {
        if (value == null || value.isBlank()) return "";
        String v = value.trim();
        if (v.startsWith("/") || v.startsWith("https://") || v.startsWith("http://")) {
            return v;
        }
        return "";
    }

    private static String sanitizeCss(String css) {
        return io.blocktics.apps.cms.security.CmsHtmlSanitizer.sanitizeCss(css);
    }

    private static String darkenHex(String hex, double factor) {
        int r = (int) Math.max(0, Math.round(Integer.parseInt(hex.substring(1, 3), 16) * factor));
        int g = (int) Math.max(0, Math.round(Integer.parseInt(hex.substring(3, 5), 16) * factor));
        int b = (int) Math.max(0, Math.round(Integer.parseInt(hex.substring(5, 7), 16) * factor));
        return String.format("#%02x%02x%02x", r, g, b);
    }

    private static String tintHex(String hex, double whiteMix) {
        int r = (int) Math.min(255, Math.round(Integer.parseInt(hex.substring(1, 3), 16) * (1 - whiteMix) + 255 * whiteMix));
        int g = (int) Math.min(255, Math.round(Integer.parseInt(hex.substring(3, 5), 16) * (1 - whiteMix) + 255 * whiteMix));
        int b = (int) Math.min(255, Math.round(Integer.parseInt(hex.substring(5, 7), 16) * (1 - whiteMix) + 255 * whiteMix));
        return String.format("#%02x%02x%02x", r, g, b);
    }
}
