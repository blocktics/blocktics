package io.blocktics.apps.cms.web;

import java.util.Locale;
import java.util.Map;

import static java.util.Map.entry;

/**
 * Textos fijos del sitio público (cabecera, pie y widgets) en los idiomas que ofrece el CMS. El idioma se
 * resuelve por su código base ({@code pt-BR → pt}); si no está, se usa español.
 */
public final class CmsChromeLabels {

    private static final Map<String, Map<String, String>> LABELS = Map.of(
            "es", Map.ofEntries(
                    entry("rights", "Todos los derechos reservados."), entry("admin", "Acceso Admin"),
                    entry("poweredBy", "Desarrollado sobre"), entry("menu", "Menú"),
                    entry("language", "Idioma"), entry("scheme", "Modo claro / oscuro"),
                    entry("navigation", "Navegación"), entry("information", "Información"),
                    entry("ready", "¿Listo para comenzar con {site}?"), entry("contact", "Contáctanos"),
                    entry("backTo", "Volver a"), entry("readMore", "Leer más"),
                    entry("noContents", "No hay publicaciones disponibles en esta categoría."), entry("minRead", "min de lectura"),
                    entry("tags", "Etiquetas:"), entry("sideNav", "Navegación lateral"),
                    entry("noNavItems", "Sin elementos en este nivel de navegación."),
                    entry("phone", "Teléfono:"), entry("email", "Correo:"), entry("hours", "Horario:"), entry("address", "Dirección:"),
                    entry("contactTitle", "Contacto"), entry("breadcrumb", "Ruta de navegación")),
            "en", Map.ofEntries(
                    entry("rights", "All rights reserved."), entry("admin", "Admin access"),
                    entry("poweredBy", "Built on"), entry("menu", "Menu"),
                    entry("language", "Language"), entry("scheme", "Light / dark mode"),
                    entry("navigation", "Navigation"), entry("information", "Information"),
                    entry("ready", "Ready to get started with {site}?"), entry("contact", "Contact us"),
                    entry("backTo", "Back to"), entry("readMore", "Read more"),
                    entry("noContents", "There are no posts in this category yet."), entry("minRead", "min read"),
                    entry("tags", "Tags:"), entry("sideNav", "Side navigation"),
                    entry("noNavItems", "No items at this navigation level."),
                    entry("phone", "Phone:"), entry("email", "Email:"), entry("hours", "Hours:"), entry("address", "Address:"),
                    entry("contactTitle", "Contact"), entry("breadcrumb", "Breadcrumb")),
            "pt", Map.ofEntries(
                    entry("rights", "Todos os direitos reservados."), entry("admin", "Acesso admin"),
                    entry("poweredBy", "Desenvolvido sobre"), entry("menu", "Menu"),
                    entry("language", "Idioma"), entry("scheme", "Modo claro / escuro"),
                    entry("navigation", "Navegação"), entry("information", "Informações"),
                    entry("ready", "Pronto para começar com {site}?"), entry("contact", "Fale conosco"),
                    entry("backTo", "Voltar para"), entry("readMore", "Ler mais"),
                    entry("noContents", "Não há publicações disponíveis nesta categoria."), entry("minRead", "min de leitura"),
                    entry("tags", "Tags:"), entry("sideNav", "Navegação lateral"),
                    entry("noNavItems", "Nenhum item neste nível de navegação."),
                    entry("phone", "Telefone:"), entry("email", "E-mail:"), entry("hours", "Horário:"), entry("address", "Endereço:"),
                    entry("contactTitle", "Contato"), entry("breadcrumb", "Trilha de navegação")),
            "fr", Map.ofEntries(
                    entry("rights", "Tous droits réservés."), entry("admin", "Accès admin"),
                    entry("poweredBy", "Développé sur"), entry("menu", "Menu"),
                    entry("language", "Langue"), entry("scheme", "Mode clair / sombre"),
                    entry("navigation", "Navigation"), entry("information", "Informations"),
                    entry("ready", "Prêt à commencer avec {site} ?"), entry("contact", "Contactez-nous"),
                    entry("backTo", "Retour à"), entry("readMore", "Lire la suite"),
                    entry("noContents", "Aucune publication dans cette catégorie."), entry("minRead", "min de lecture"),
                    entry("tags", "Étiquettes :"), entry("sideNav", "Navigation latérale"),
                    entry("noNavItems", "Aucun élément à ce niveau de navigation."),
                    entry("phone", "Téléphone :"), entry("email", "E-mail :"), entry("hours", "Horaires :"), entry("address", "Adresse :"),
                    entry("contactTitle", "Contact"), entry("breadcrumb", "Fil d’Ariane")),
            "zh", Map.ofEntries(
                    entry("rights", "保留所有权利。"), entry("admin", "管理后台"),
                    entry("poweredBy", "开发平台："), entry("menu", "菜单"),
                    entry("language", "语言"), entry("scheme", "浅色 / 深色模式"),
                    entry("navigation", "导航"), entry("information", "信息"),
                    entry("ready", "准备好开始使用 {site} 了吗？"), entry("contact", "联系我们"),
                    entry("backTo", "返回"), entry("readMore", "阅读更多"),
                    entry("noContents", "该分类下暂无内容。"), entry("minRead", "分钟阅读"),
                    entry("tags", "标签："), entry("sideNav", "侧边导航"),
                    entry("noNavItems", "此导航层级没有内容。"),
                    entry("phone", "电话："), entry("email", "邮箱："), entry("hours", "时间："), entry("address", "地址："),
                    entry("contactTitle", "联系方式"), entry("breadcrumb", "面包屑导航")),
            "ja", Map.ofEntries(
                    entry("rights", "無断転載を禁じます。"), entry("admin", "管理画面"),
                    entry("poweredBy", "開発基盤："), entry("menu", "メニュー"),
                    entry("language", "言語"), entry("scheme", "ライト / ダークモード"),
                    entry("navigation", "ナビゲーション"), entry("information", "情報"),
                    entry("ready", "{site} を始めてみませんか？"), entry("contact", "お問い合わせ"),
                    entry("backTo", "戻る："), entry("readMore", "続きを読む"),
                    entry("noContents", "このカテゴリーにはまだ記事がありません。"), entry("minRead", "分で読めます"),
                    entry("tags", "タグ："), entry("sideNav", "サイドナビゲーション"),
                    entry("noNavItems", "この階層に項目はありません。"),
                    entry("phone", "電話："), entry("email", "メール："), entry("hours", "受付時間："), entry("address", "住所："),
                    entry("contactTitle", "お問い合わせ先"), entry("breadcrumb", "パンくずリスト"))
    );

    private CmsChromeLabels() {}

    public static Map<String, String> forLocale(String locale) {
        if (locale == null || locale.isBlank()) return LABELS.get("es");
        String lang = Locale.forLanguageTag(locale.trim().replace('_', '-')).getLanguage();
        return LABELS.getOrDefault(lang.toLowerCase(Locale.ROOT), LABELS.get("es"));
    }
}
