package io.blocktics.apps.cms.widget.provider;

import io.blocktics.apps.cms.domain.Content;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.platform.widget.PageWidgetDefinition;
import io.blocktics.platform.widget.PageWidgetDefinition.ConfigField;
import io.blocktics.platform.widget.PageWidgetProvider;
import io.blocktics.platform.widget.PageWidgetRenderContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Proveedor de widgets de consulta dinámica de contenidos web ({@code content-list}).
 */
@Component
public class CmsContentWidgetProvider implements PageWidgetProvider {

    private final ContentRepository contentRepository;

    public CmsContentWidgetProvider() {
        this(null);
    }

    @Autowired
    public CmsContentWidgetProvider(ContentRepository contentRepository) {
        this.contentRepository = contentRepository;
    }

    @Override
    public int order() {
        return 20;
    }

    @Override
    public List<PageWidgetDefinition> definitions() {
        return List.of(contentList());
    }

    @Override
    public void enrichContext(String widgetCode,
                              PageWidgetRenderContext renderContext,
                              Map<String, Object> templateContext) {
        if (!"content-list".equals(widgetCode) || contentRepository == null) {
            return;
        }
        String categoryFilter = renderContext.configString("category", "");
        int limit = parseLimit(renderContext.config().get("limit"), 6);

        List<Content> candidates = contentRepository.findForSiteIncludingGlobal(
                renderContext.siteId(), renderContext.instanceId());
        List<Map<String, Object>> items = new ArrayList<>();
        if (candidates != null) {
            for (Content c : candidates) {
                if (Boolean.TRUE.equals(c.getArchived()) || !c.isShownToVisitors()) {
                    continue;
                }
                if (!categoryFilter.isEmpty() && (c.getCategory() == null || !categoryFilter.equalsIgnoreCase(c.getCategory().trim()))) {
                    continue;
                }
                Map<String, Object> cm = new HashMap<>();
                cm.put("id", c.getId() != null ? c.getId().toString() : "");
                cm.put("title", c.getTitle() != null ? c.getTitle() : "");
                cm.put("slug", c.getSlug() != null ? c.getSlug() : "");
                cm.put("excerpt", c.getExcerpt() != null ? c.getExcerpt() : "");
                cm.put("category", c.getCategory() != null ? c.getCategory() : "");
                cm.put("featuredImageUrl", c.getFeaturedImageUrl() != null ? c.getFeaturedImageUrl() : "");
                cm.put("url", (renderContext.pageBasePath() != null ? renderContext.pageBasePath() : "")
                        + "/" + (c.getSlug() != null ? c.getSlug() : ""));
                items.add(cm);
                if (items.size() >= limit) {
                    break;
                }
            }
        }
        templateContext.put("contents", items);
        templateContext.put("categoryLabel", categoryFilter);
        templateContext.put("hasContents", !items.isEmpty());
    }

    private PageWidgetDefinition contentList() {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("title", "Publicaciones recientes");
        defaults.put("category", "");
        defaults.put("limit", 6);
        defaults.put("showExcerpt", true);

        String template = """
                <section class="space-y-4">
                  {{#if config.title}}
                  <div class="flex items-center justify-between">
                    <h2 class="text-xl font-bold text-slate-900">{{config.title}}</h2>
                    {{#if config.category}}
                    <span class="px-2.5 py-1 rounded-full text-xs font-semibold bg-brand-50 text-brand-700">{{categoryLabel}}</span>
                    {{/if}}
                  </div>
                  {{/if}}
                  {{#if hasContents}}
                  <div class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-5">
                    {{#each contents}}
                    <article class="bg-white border border-slate-200 rounded-xl overflow-hidden shadow-xs hover:shadow-md hover:border-brand-200 transition-all flex flex-col justify-between">
                      <div>
                        {{#if featuredImageUrl}}
                        <a href="{{url}}" class="block h-40 overflow-hidden bg-slate-100">
                          <img src="{{featuredImageUrl}}" alt="{{title}}" class="w-full h-full object-cover hover:scale-105 transition-transform duration-300"/>
                        </a>
                        {{/if}}
                        <div class="p-5">
                          {{#if category}}
                          <span class="inline-block px-2 py-0.5 text-[11px] font-semibold rounded bg-slate-100 text-slate-600 mb-2">{{category}}</span>
                          {{/if}}
                          <h3 class="text-base font-bold text-slate-900 leading-snug">
                            <a href="{{url}}" class="hover:text-brand-600 transition-colors">{{title}}</a>
                          </h3>
                          {{#if config.showExcerpt}}
                            {{#if excerpt}}
                            <p class="mt-2 text-sm text-slate-600 line-clamp-3">{{excerpt}}</p>
                            {{/if}}
                          {{/if}}
                        </div>
                      </div>
                      <div class="px-5 pb-4 pt-3 border-t border-slate-100">
                        <a href="{{url}}" class="text-xs font-semibold text-brand-600 hover:text-brand-700">{{labels.readMore}} →</a>
                      </div>
                    </article>
                    {{/each}}
                  </div>
                  {{else}}
                  <div class="bg-slate-50 border border-dashed border-slate-200 rounded-xl p-6 text-center text-sm text-slate-500">
                    {{labels.noContents}}
                  </div>
                  {{/if}}
                </section>
                """;

        return new PageWidgetDefinition(
                "content-list",
                "Listado Dinámico de Contenidos",
                "Contenido",
                "Muestra tarjetas de contenidos publicados del sitio filtrables por categoría y límite.",
                "squares-2x2",
                List.of("main", "sidebar"),
                defaults,
                List.of(
                        ConfigField.text("title", "Título de la sección", "Novedades y artículos"),
                        ConfigField.text("category", "Filtrar por categoría (opcional)", "servicios"),
                        ConfigField.number("limit", "Cantidad máxima", "6"),
                        ConfigField.bool("showExcerpt", "Mostrar resumen (excerpt)")
                ),
                List.of("contents[].title", "contents[].excerpt", "contents[].category", "contents[].url", "hasContents", "config.title", "categoryLabel", "labels.readMore", "config.showExcerpt"),
                template
        );
    }

    private int parseLimit(Object raw, int defaultVal) {
        if (raw == null) return defaultVal;
        try {
            int parsed = Integer.parseInt(raw.toString().trim());
            return Math.max(1, Math.min(parsed, 50));
        } catch (NumberFormatException e) {
            return defaultVal;
        }
    }
}
