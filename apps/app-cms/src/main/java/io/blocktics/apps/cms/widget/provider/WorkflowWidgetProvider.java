package io.blocktics.apps.cms.widget.provider;

import io.blocktics.apps.cms.widget.PublicWorkflowLinks;
import io.blocktics.platform.widget.PageWidgetDefinition;
import io.blocktics.platform.widget.PageWidgetDefinition.ConfigField;
import io.blocktics.platform.widget.PageWidgetProvider;
import io.blocktics.platform.widget.PageWidgetRenderContext;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Proveedor del widget {@code workflow-embed} para incrustar flujos de trabajo y micro-aplicaciones
 * directamente en páginas CMS mediante HTMX inline (por defecto) o iframe opcional.
 */
@Component
public class WorkflowWidgetProvider implements PageWidgetProvider {

    private static final Pattern SAFE_WORKFLOW_SLUG = Pattern.compile("^[a-z0-9][a-z0-9_-]{0,100}$");
    private static final Pattern SAFE_OBJECT_CODE = Pattern.compile("^[a-z0-9][a-z0-9_-]{0,63}$");
    private static final Pattern SAFE_MIN_HEIGHT = Pattern.compile("^[0-9]{2,4}(px|rem|vh)$");
    private static final Pattern SAFE_PARAM_NAME = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");
    private static final int MAX_PREFILL_PARAM_LENGTH = 500;

    @Override
    public int order() {
        return 40;
    }

    @Override
    public List<PageWidgetDefinition> definitions() {
        return List.of(workflowEmbed());
    }

    @Override
    public void enrichConfig(String widgetCode, Map<String, Object> mergedConfig) {
        if (!"workflow-embed".equals(widgetCode)) {
            return;
        }
        Object mode = mergedConfig.get("renderMode");
        String modeStr = mode != null ? mode.toString().trim().toLowerCase(Locale.ROOT) : "inline";
        mergedConfig.put("isIframeMode", "iframe".equals(modeStr));
        mergedConfig.put("isInlineMode", !"iframe".equals(modeStr));
    }

    @Override
    public void enrichContext(String widgetCode,
                              PageWidgetRenderContext renderContext,
                              Map<String, Object> templateContext) {
        if (!"workflow-embed".equals(widgetCode)) {
            return;
        }
        String slug = renderContext.configString("workflowSlug", "").toLowerCase(Locale.ROOT);
        String height = renderContext.configString("height", "480px");
        String safeHeight = SAFE_MIN_HEIGHT.matcher(height).matches() ? height : "480px";
        String objectCode = renderContext.configString("objectCode", "").toLowerCase(Locale.ROOT);
        String rawEntryId = renderContext.configString("entryId", "");
        if (rawEntryId.isEmpty()) {
            rawEntryId = renderContext.queryParam("entryId");
        }
        String safeEntryId = isValidUuid(rawEntryId) ? rawEntryId : "";
        String safeObjectCode = SAFE_OBJECT_CODE.matcher(objectCode).matches() ? objectCode : "";

        if (!slug.isEmpty() && SAFE_WORKFLOW_SLUG.matcher(slug).matches()) {
            StringBuilder query = new StringBuilder();
            if (!safeEntryId.isEmpty()) {
                appendParam(query, "entryId", safeEntryId);
                if (!safeObjectCode.isEmpty()) {
                    appendParam(query, "objectCode", safeObjectCode);
                }
            } else if (!safeObjectCode.isEmpty()) {
                appendParam(query, "objectCode", safeObjectCode);
            }
            String prefillParams = renderContext.configString("prefillParams", "");
            if (!prefillParams.isEmpty()) {
                for (String rawParam : prefillParams.split(",")) {
                    String param = rawParam.trim();
                    if (param.isEmpty() || !SAFE_PARAM_NAME.matcher(param).matches()) continue;
                    if ("entryId".equals(param) || "objectCode".equals(param) || "instance".equals(param) || "site".equals(param)) continue;
                    String val = renderContext.queryParam(param);
                    if (!val.isEmpty() && val.length() <= MAX_PREFILL_PARAM_LENGTH) {
                        appendParam(query, URLEncoder.encode(param, StandardCharsets.UTF_8),
                                URLEncoder.encode(val, StandardCharsets.UTF_8));
                    }
                }
            }
            // Visitantes sin sesión: el flujo se resuelve en la instancia del sitio que se está mostrando
            // (registrada por el servidor en la sesión HTTP; el parámetro solo elige entre las registradas).
            UUID siteInstanceId = renderContext.instanceId();

            templateContext.put("hasValidWorkflow", true);
            templateContext.put("workflowUrl", PublicWorkflowLinks.withSiteInstance("/w/" + slug + query, siteInstanceId, renderContext.siteId()));
            templateContext.put("workflowEmbedUrl", PublicWorkflowLinks.withSiteInstance("/w/" + slug + "/embed" + query, siteInstanceId, renderContext.siteId()));
            templateContext.put("workflowHeight", safeHeight);
        } else {
            templateContext.put("hasValidWorkflow", false);
            templateContext.put("workflowUrl", "");
            templateContext.put("workflowEmbedUrl", "");
            templateContext.put("workflowHeight", safeHeight);
        }
    }

    private static void appendParam(StringBuilder query, String name, String value) {
        query.append(query.isEmpty() ? '?' : '&').append(name).append('=').append(value);
    }

    private boolean isValidUuid(String val) {
        if (val == null || val.isBlank()) return false;
        try {
            UUID.fromString(val.trim());
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private PageWidgetDefinition workflowEmbed() {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("workflowSlug", "");
        defaults.put("renderMode", "inline");
        defaults.put("objectCode", "");
        defaults.put("entryId", "");
        defaults.put("prefillParams", "");
        defaults.put("title", "");
        defaults.put("subtitle", "");
        defaults.put("height", "480px");

        String template = """
                <section class="space-y-4">
                  {{#if config.title}}
                  <div>
                    <h2 class="text-2xl sm:text-3xl font-extrabold text-slate-900 tracking-tight">{{config.title}}</h2>
                    {{#if config.subtitle}}
                    <p class="mt-1.5 text-sm text-slate-600">{{config.subtitle}}</p>
                    {{/if}}
                  </div>
                  {{/if}}
                  {{#if hasValidWorkflow}}
                    {{#if config.isIframeMode}}
                    <div class="bg-white border border-slate-200/80 rounded-2xl overflow-hidden shadow-xs">
                      <iframe src="{{workflowUrl}}" title="{{config.title}}" loading="lazy"
                              style="width:100%;min-height:{{workflowHeight}};border:0;display:block;"></iframe>
                      <div class="px-4 py-2.5 bg-slate-50 border-t border-slate-100 flex items-center justify-end">
                        <a href="{{workflowUrl}}" target="_blank" class="text-xs font-semibold text-brand-600 hover:underline">Abrir en pantalla completa ↗</a>
                      </div>
                    </div>
                    {{else}}
                    <div class="bg-white border border-slate-200/80 rounded-2xl overflow-hidden shadow-xs">
                      <div class="p-6 sm:p-8"
                           hx-get="{{workflowEmbedUrl}}"
                           hx-trigger="load"
                           hx-swap="innerHTML"
                           style="min-height:{{workflowHeight}};">
                        <div class="flex items-center justify-center py-10 text-sm text-slate-400">
                          Cargando flujo interactivo...
                        </div>
                      </div>
                      <div class="px-4 py-2.5 bg-slate-50 border-t border-slate-100 flex items-center justify-end">
                        <a href="{{workflowUrl}}" target="_blank" class="text-xs font-semibold text-brand-600 hover:underline">Abrir en pantalla completa ↗</a>
                      </div>
                    </div>
                    {{/if}}
                  {{else}}
                  <div class="bg-indigo-50/60 border border-dashed border-indigo-300 rounded-2xl p-6 text-center space-y-1.5">
                    <p class="text-sm font-semibold text-indigo-900">Formulario / Flujo Interactivo (Micro-App)</p>
                    <p class="text-xs text-indigo-700">Selecciona un flujo publicado en este componente (ej. <code>registro-paciente</code>).</p>
                  </div>
                  {{/if}}
                </section>
                """;

        return new PageWidgetDefinition(
                "workflow-embed",
                "Formulario / Flujo Interactivo",
                "Interacción y Procesos",
                "Monta un flujo de trabajo publicado inline vía HTMX (o en iframe) conectado a Objetos Dinámicos, con precarga opcional por entryId.",
                "clipboard-document-check",
                List.of("main", "hero", "sidebar"),
                defaults,
                List.of(
                        ConfigField.workflowSelect("workflowSlug", "Flujo publicado", "Selecciona un flujo publicado"),
                        ConfigField.select("renderMode", "Modo de montaje", List.of("inline", "iframe")),
                        ConfigField.objectSelect("objectCode", "Objeto a precargar (opcional, para edición)", "Solo si el flujo edita un registro"),
                        ConfigField.text("entryId", "ID fijo de registro (opcional; vacío = lee ?entryId=)", ""),
                        ConfigField.text("prefillParams", "Parámetros URL a reenviar para precarga (separados por coma)", "especialidad,marca"),
                        ConfigField.text("title", "Título (opcional)", "Completa tu solicitud"),
                        ConfigField.text("subtitle", "Subtítulo (opcional)", "Los datos se registran automáticamente en el sistema"),
                        ConfigField.text("height", "Altura mínima (ej. 480px)", "480px")
                ),
                List.of("hasValidWorkflow", "workflowUrl", "workflowEmbedUrl", "workflowHeight", "config.workflowSlug", "config.isInlineMode", "config.isIframeMode", "config.title", "config.subtitle"),
                template
        );
    }
}
