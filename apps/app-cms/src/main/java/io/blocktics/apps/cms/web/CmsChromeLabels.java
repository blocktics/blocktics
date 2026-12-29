package io.blocktics.apps.cms.web;

import java.util.Locale;
import java.util.Map;

/**
 * Textos fijos del chrome público (cabecera y pie) en los idiomas que ofrece el CMS. El idioma se
 * resuelve por su código base ({@code pt-BR → pt}); si no está, se usa español.
 */
public final class CmsChromeLabels {

    private static final Map<String, Map<String, String>> LABELS = Map.of(
            "es", Map.of("rights", "Todos los derechos reservados.", "admin", "Acceso Admin",
                    "poweredBy", "Impulsado por", "menu", "Menú", "language", "Idioma",
                    "scheme", "Modo claro / oscuro"),
            "en", Map.of("rights", "All rights reserved.", "admin", "Admin access",
                    "poweredBy", "Powered by", "menu", "Menu", "language", "Language",
                    "scheme", "Light / dark mode"),
            "pt", Map.of("rights", "Todos os direitos reservados.", "admin", "Acesso admin",
                    "poweredBy", "Desenvolvido com", "menu", "Menu", "language", "Idioma",
                    "scheme", "Modo claro / escuro"),
            "fr", Map.of("rights", "Tous droits réservés.", "admin", "Accès admin",
                    "poweredBy", "Propulsé par", "menu", "Menu", "language", "Langue",
                    "scheme", "Mode clair / sombre"),
            "zh", Map.of("rights", "保留所有权利。", "admin", "管理后台",
                    "poweredBy", "技术支持", "menu", "菜单", "language", "语言",
                    "scheme", "浅色 / 深色模式")
    );

    private CmsChromeLabels() {}

    public static Map<String, String> forLocale(String locale) {
        if (locale == null || locale.isBlank()) return LABELS.get("es");
        String lang = Locale.forLanguageTag(locale.trim().replace('_', '-')).getLanguage();
        return LABELS.getOrDefault(lang.toLowerCase(Locale.ROOT), LABELS.get("es"));
    }
}
