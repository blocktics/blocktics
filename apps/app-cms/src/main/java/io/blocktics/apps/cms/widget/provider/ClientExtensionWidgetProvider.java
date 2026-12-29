package io.blocktics.apps.cms.widget.provider;

import io.blocktics.platform.widget.PageWidgetDefinition;
import io.blocktics.platform.widget.PageWidgetDefinition.ConfigField;
import io.blocktics.platform.widget.PageWidgetProvider;
import io.blocktics.platform.widget.PageWidgetRenderContext;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Proveedor del widget {@code client-extension} para montar islas interactivas
 * (React, Vue, Svelte o Web Components estándar mediante Custom Elements).
 */
@Component
public class ClientExtensionWidgetProvider implements PageWidgetProvider {

    private static final Pattern SAFE_CUSTOM_ELEMENT_TAG = Pattern.compile("^[a-z][a-z0-9-]*-[a-z0-9-]*$");
    private static final Pattern SAFE_MIN_HEIGHT = Pattern.compile("^[0-9]{2,4}(px|rem|vh)$");

    @Override
    public int order() {
        return 50;
    }

    @Override
    public List<PageWidgetDefinition> definitions() {
        return List.of(clientExtension());
    }

    @Override
    public void enrichContext(String widgetCode,
                              PageWidgetRenderContext renderContext,
                              Map<String, Object> templateContext) {
        if (!"client-extension".equals(widgetCode)) {
            return;
        }
        String tagName = renderContext.configString("tagName", "");
        String scriptUrl = renderContext.configString("scriptUrl", "");
        String cssUrl = renderContext.configString("cssUrl", "");
        if (cssUrl.isEmpty()) {
            cssUrl = renderContext.configString("styleUrl", "");
        }
        String propsJson = renderContext.configString("propsJson", "{}");
        String minHeight = renderContext.configString("minHeight", "340px");
        boolean fullBleed = Boolean.parseBoolean(renderContext.configString("fullBleed", "false"));
        templateContext.put("fullBleed", fullBleed);

        if (tagName.isEmpty() && scriptUrl.isEmpty()) {
            templateContext.put("hasValidExtension", false);
            templateContext.put("extensionError", "");
            templateContext.put("extensionMountHtml", "");
            return;
        }
        if (!SAFE_CUSTOM_ELEMENT_TAG.matcher(tagName).matches()) {
            templateContext.put("hasValidExtension", false);
            templateContext.put("extensionError", "tagName inválido: debe ser un Custom Element en minúsculas con guion (ej. bt-mi-widget).");
            templateContext.put("extensionMountHtml", "");
            return;
        }
        if (!isSafeExtensionUrl(scriptUrl)) {
            templateContext.put("hasValidExtension", false);
            templateContext.put("extensionError", "scriptUrl inválido: solo se permiten rutas /extensions/..., /cms/... o URLs https://.");
            templateContext.put("extensionMountHtml", "");
            return;
        }
        if (!cssUrl.isEmpty() && !isSafeExtensionUrl(cssUrl)) {
            templateContext.put("hasValidExtension", false);
            templateContext.put("extensionError", "cssUrl inválido: solo se permiten rutas /extensions/..., /cms/... o URLs https://.");
            templateContext.put("extensionMountHtml", "");
            return;
        }

        String safeMinHeight = SAFE_MIN_HEIGHT.matcher(minHeight).matches() ? minHeight : "340px";
        String siteCode = renderContext.siteCode() != null ? HtmlUtils.htmlEscape(renderContext.siteCode()) : "";
        String pageSlug = renderContext.pageSlug() != null ? HtmlUtils.htmlEscape(renderContext.pageSlug()) : "";
        String safeBasePath = renderContext.pageBasePath() != null ? HtmlUtils.htmlEscape(renderContext.pageBasePath()) : "";
        // Idioma: el de la config si se fijó; si no, el idioma activo de la página.
        Object pageLocale = templateContext.get("locale");
        String activeLocale = HtmlUtils.htmlEscape(renderContext.configString("locale",
                pageLocale != null && !pageLocale.toString().isBlank() ? pageLocale.toString() : "es"));
        String escapedProps = HtmlUtils.htmlEscape(propsJson.isEmpty() ? "{}" : propsJson);
        String escapedScriptUrl = HtmlUtils.htmlEscape(scriptUrl);

        StringBuilder html = new StringBuilder();
        if (!cssUrl.isEmpty()) {
            html.append("<link rel=\"stylesheet\" href=\"").append(HtmlUtils.htmlEscape(cssUrl)).append("\"/>");
        }
        html.append("<").append(tagName)
                .append(" data-site=\"").append(siteCode).append("\"")
                .append(" data-page=\"").append(pageSlug).append("\"")
                .append(" data-base-path=\"").append(safeBasePath).append("\"")
                .append(" data-locale=\"").append(activeLocale).append("\"")
                .append(" data-props=\"").append(escapedProps).append("\"")
                .append(" style=\"display:block;min-height:").append(safeMinHeight).append("\"></")
                .append(tagName).append(">");
        html.append("<script type=\"module\" src=\"").append(escapedScriptUrl).append("\"></script>");

        templateContext.put("hasValidExtension", true);
        templateContext.put("extensionError", "");
        templateContext.put("extensionMountHtml", html.toString());
    }

    private boolean isSafeExtensionUrl(String url) {
        if (url == null || url.isBlank()) return false;
        for (int i = 0; i < url.length(); i++) {
            char c = url.charAt(i);
            if (Character.isWhitespace(c) || c == '"' || c == '\'' || c == '<' || c == '>') {
                return false;
            }
        }
        return url.startsWith("/extensions/") || url.startsWith("/cms/") || url.startsWith("https://");
    }

    private PageWidgetDefinition clientExtension() {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("eyebrow", "Client Extension");
        defaults.put("title", "");
        defaults.put("subtitle", "");
        defaults.put("tagName", "");
        defaults.put("scriptUrl", "");
        defaults.put("cssUrl", "");
        defaults.put("styleUrl", "");
        defaults.put("fullBleed", false);
        defaults.put("propsJson", "{}");
        defaults.put("minHeight", "340px");

        String template = """
                {{#if fullBleed}}
                <div class="w-full">
                  {{#if hasValidExtension}}
                  {{{extensionMountHtml}}}
                  {{else}}
                  <div class="bg-slate-50 border border-dashed border-slate-300 rounded-2xl p-6 text-center space-y-2">
                    <p class="text-sm font-semibold text-slate-700">Client Extension (React / Vue / Svelte / Web Component)</p>
                    {{#if extensionError}}
                    <p class="text-xs text-red-600 font-medium">{{extensionError}}</p>
                    {{/if}}
                  </div>
                  {{/if}}
                </div>
                {{else}}
                <section class="space-y-4">
                  {{#if config.title}}
                  <div class="max-w-3xl">
                    {{#if config.eyebrow}}
                    <span class="inline-flex items-center gap-2 px-3 py-1 rounded-full text-xs font-bold uppercase tracking-wider bg-brand-50 text-brand-700 mb-2">
                      <span class="w-1.5 h-1.5 rounded-full bg-brand-600"></span>
                      {{config.eyebrow}}
                    </span>
                    {{/if}}
                    <h2 class="text-2xl sm:text-3xl font-extrabold text-slate-900 tracking-tight">{{config.title}}</h2>
                    {{#if config.subtitle}}
                    <p class="mt-2 text-sm sm:text-base text-slate-600">{{config.subtitle}}</p>
                    {{/if}}
                  </div>
                  {{/if}}
                  {{#if hasValidExtension}}
                  <div class="rounded-3xl overflow-hidden">
                    {{{extensionMountHtml}}}
                  </div>
                  {{else}}
                  <div class="bg-slate-50 border border-dashed border-slate-300 rounded-2xl p-6 text-center space-y-2">
                    <p class="text-sm font-semibold text-slate-700">Client Extension (React / Vue / Svelte / Web Component)</p>
                    {{#if extensionError}}
                    <p class="text-xs text-red-600 font-medium">{{extensionError}}</p>
                    {{else}}
                    <p class="text-xs text-slate-500">Configura <code>tagName</code> (ej. <code>bt-architecture-explorer</code>) y <code>scriptUrl</code> (ej. <code>/extensions/bt-architecture-explorer.js</code>).</p>
                    {{/if}}
                  </div>
                  {{/if}}
                </section>
                {{/if}}
                """;

        return new PageWidgetDefinition(
                "client-extension",
                "Client Extension (React / Web Component)",
                "Extensibilidad",
                "Monta una isla interactiva construida en React, Vue, Svelte o Web Component estándar mediante Custom Elements.",
                "cpu-chip",
                List.of("hero", "main", "sidebar"),
                defaults,
                List.of(
                        ConfigField.text("eyebrow", "Etiqueta superior (opcional)", "Isla interactiva"),
                        ConfigField.text("title", "Título (opcional)", "Explorador interactivo"),
                        ConfigField.text("subtitle", "Subtítulo (opcional)", "Componente Web Component / React montado en caliente"),
                        ConfigField.text("tagName", "Custom Element tag (con guion)", "bt-architecture-explorer"),
                        ConfigField.text("scriptUrl", "URL módulo ES (/extensions/..., /cms/... o https://...)", "/extensions/bt-architecture-explorer.js"),
                        ConfigField.text("cssUrl", "URL CSS opcional", ""),
                        ConfigField.bool("fullBleed", "Modo pantalla completa (sin encabezado CMS)"),
                        ConfigField.textarea("propsJson", "Props JSON (pasadas en data-props)", "{\"defaultTab\":\"core\"}"),
                        ConfigField.text("minHeight", "Altura mínima (ej. 340px)", "340px")
                ),
                List.of("hasValidExtension", "extensionMountHtml", "extensionError", "fullBleed", "config.eyebrow", "config.title", "config.subtitle", "config.tagName", "config.scriptUrl"),
                template
        );
    }
}
