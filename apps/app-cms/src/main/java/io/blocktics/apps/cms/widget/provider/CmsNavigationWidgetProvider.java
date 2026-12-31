package io.blocktics.apps.cms.widget.provider;

import io.blocktics.platform.widget.PageWidgetDefinition;
import io.blocktics.platform.widget.PageWidgetDefinition.ConfigField;
import io.blocktics.platform.widget.PageWidgetProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Proveedor de widgets nativos de navegación estructural del CMS:
 * {@code site-nav}, {@code breadcrumbs-header} y {@code site-footer}.
 */
@Component
public class CmsNavigationWidgetProvider implements PageWidgetProvider {

    /** Destino de «Desarrollado sobre BlockTics». Vacío = texto sin enlace (RULE-PAGE-005). */
    @Value("${blocktics.brand.url:}")
    private String brandUrl = "";

    @Override
    public int order() {
        return 10;
    }

    @Override
    public List<PageWidgetDefinition> definitions() {
        return List.of(siteNav(), breadcrumbsHeader(), siteFooter());
    }

    @Override
    public void enrichConfig(String widgetCode, Map<String, Object> mergedConfig) {
        if ("site-nav".equals(widgetCode)) {
            Object orientation = mergedConfig.get("orientation");
            mergedConfig.put("isVertical", orientation != null && "vertical".equalsIgnoreCase(orientation.toString()));
        } else if ("site-footer".equals(widgetCode)) {
            mergedConfig.put("brandUrl", brandUrl);
        }
    }

    private PageWidgetDefinition siteNav() {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("source", "pages");
        defaults.put("rootMode", "root");
        defaults.put("rootPageSlug", "");
        defaults.put("menuCode", "");
        defaults.put("maxDepth", "2");
        defaults.put("orientation", "horizontal");
        defaults.put("title", "");
        defaults.put("showBrand", true);
        defaults.put("ctaLabel", "");
        defaults.put("ctaUrl", "");

        String template = """
                {{#if config.isVertical}}
                <nav class="bg-white border border-slate-200 rounded-2xl p-4 shadow-xs" aria-label="{{labels.sideNav}}">
                  {{#if config.title}}
                  <div class="pb-2.5 mb-2.5 border-b border-slate-100 text-xs font-bold uppercase tracking-wider text-slate-500">{{config.title}}</div>
                  {{else}}
                    {{#if config.showBrand}}
                    <div class="pb-3 mb-3 border-b border-slate-100">
                      <a href="{{pageBasePath}}" class="text-sm font-bold text-slate-900 hover:text-brand-600">{{site.name}}</a>
                    </div>
                    {{/if}}
                  {{/if}}
                  {{#if hasPages}}
                  <ul class="space-y-1">
                    {{#each pages}}
                    <li>
                      <a href="{{url}}" target="{{target}}"
                         class="flex items-center justify-between px-3 py-2 rounded-xl text-sm font-medium transition-colors {{#if active}}bg-brand-50 text-brand-700 font-semibold{{else}}{{#if activeBranch}}text-brand-700 font-semibold bg-slate-50{{else}}text-slate-600 hover:bg-slate-50 hover:text-slate-900{{/if}}{{/if}}">
                        <span>{{title}}</span>
                      </a>
                      {{#if hasChildren}}
                      <ul class="mt-1 ml-3 pl-3 border-l border-slate-200 space-y-1">
                        {{#each children}}
                        <li>
                          <a href="{{url}}" target="{{target}}"
                             class="block px-2.5 py-1.5 rounded-lg text-xs font-medium transition-colors {{#if active}}bg-brand-50 text-brand-700 font-semibold{{else}}text-slate-600 hover:bg-slate-50 hover:text-slate-900{{/if}}">
                            {{title}}
                          </a>
                          {{#if hasChildren}}
                          <ul class="mt-1 ml-3 pl-2.5 border-l border-slate-100 space-y-0.5">
                            {{#each children}}
                            <li>
                              <a href="{{url}}" target="{{target}}"
                                 class="block px-2 py-1 rounded text-[11px] transition-colors {{#if active}}text-brand-700 font-semibold{{else}}text-slate-500 hover:text-slate-900{{/if}}">
                                {{title}}
                              </a>
                            </li>
                            {{/each}}
                          </ul>
                          {{/if}}
                        </li>
                        {{/each}}
                      </ul>
                      {{/if}}
                    </li>
                    {{/each}}
                  </ul>
                  {{else}}
                  <p class="text-xs text-slate-400 italic px-2 py-1">{{labels.noNavItems}}</p>
                  {{/if}}
                  {{#if config.ctaUrl}}
                  <div class="mt-4 pt-3 border-t border-slate-100">
                    <a href="{{config.ctaUrl}}" class="block w-full text-center px-3 py-2 rounded-xl bg-brand-600 hover:bg-brand-700 text-white text-sm font-semibold transition-colors">
                      {{config.ctaLabel}}
                    </a>
                  </div>
                  {{/if}}
                </nav>
                {{else}}
                <nav x-data="{ open: false }" class="bg-white/85 backdrop-blur-md border border-slate-200/80 rounded-2xl px-4 sm:px-6 py-3.5 shadow-sm relative z-30" aria-label="{{labels.navigation}}">
                  <div class="flex items-center justify-between gap-4">
                    {{#if config.showBrand}}
                    <a href="{{pageBasePath}}" class="flex items-center gap-2.5 text-base font-extrabold tracking-tight text-slate-900 hover:text-brand-600 transition-colors shrink-0">
                      <span class="inline-flex items-center justify-center w-9 h-9 rounded-xl bg-brand-600 text-white text-sm font-black shadow-sm">{{site.initial}}</span>
                      <span>{{site.name}}</span>
                    </a>
                    {{/if}}
                    <div class="hidden md:flex items-center gap-1">
                      {{#each pages}}
                      <div class="relative group">
                        <a href="{{url}}" target="{{target}}"
                           class="inline-flex items-center gap-1 px-3.5 py-2 rounded-xl text-sm font-medium transition-all {{#if active}}bg-brand-50 text-brand-700 font-semibold{{else}}{{#if activeBranch}}text-brand-700 font-semibold{{else}}text-slate-600 hover:bg-slate-100/80 hover:text-slate-900{{/if}}{{/if}}">
                          <span>{{title}}</span>
                          {{#if hasChildren}}
                          <svg class="w-3.5 h-3.5 opacity-60 group-hover:rotate-180 transition-transform" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M19 9l-7 7-7-7"/></svg>
                          {{/if}}
                        </a>
                        {{#if hasChildren}}
                        <div class="invisible opacity-0 group-hover:visible group-hover:opacity-100 transition-all duration-150 absolute left-0 top-full pt-2 w-56 z-50">
                          <div class="bg-white rounded-xl shadow-xl border border-slate-200/90 p-1.5 space-y-0.5">
                            {{#each children}}
                            <a href="{{url}}" target="{{target}}"
                               class="block px-3 py-2 rounded-lg text-xs font-medium transition-colors {{#if active}}bg-brand-50 text-brand-700 font-semibold{{else}}text-slate-700 hover:bg-slate-50 hover:text-slate-900{{/if}}">
                              {{title}}
                            </a>
                            {{#if hasChildren}}
                            <div class="pl-3 space-y-0.5">
                              {{#each children}}
                              <a href="{{url}}" target="{{target}}"
                                 class="block px-2.5 py-1 rounded text-[11px] {{#if active}}text-brand-700 font-semibold{{else}}text-slate-500 hover:text-slate-900{{/if}}">
                                └ {{title}}
                              </a>
                              {{/each}}
                            </div>
                            {{/if}}
                            {{/each}}
                          </div>
                        </div>
                        {{/if}}
                      </div>
                      {{/each}}
                    </div>
                    <div class="flex items-center gap-2 shrink-0">
                      {{#if config.ctaUrl}}
                      <a href="{{config.ctaUrl}}" class="hidden sm:inline-flex items-center px-4 py-2 rounded-xl bg-brand-600 hover:bg-brand-700 text-white text-sm font-semibold shadow-sm hover:shadow transition-all">
                        {{config.ctaLabel}}
                      </a>
                      {{/if}}
                      <button type="button" @click="open = !open" class="md:hidden p-2 rounded-xl text-slate-600 hover:bg-slate-100" aria-label="{{labels.menu}}">
                        <svg class="w-5 h-5" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M4 6h16M4 12h16M4 18h16"/></svg>
                      </button>
                    </div>
                  </div>
                  <div x-show="open" x-cloak class="md:hidden mt-3 pt-3 border-t border-slate-100 space-y-1">
                    {{#each pages}}
                    <a href="{{url}}" target="{{target}}" class="block px-3 py-2 rounded-xl text-sm font-medium {{#if active}}bg-brand-50 text-brand-700 font-semibold{{else}}text-slate-600 hover:bg-slate-50{{/if}}">{{title}}</a>
                    {{#if hasChildren}}
                    <div class="pl-4 space-y-0.5">
                      {{#each children}}
                      <a href="{{url}}" target="{{target}}" class="block px-3 py-1.5 rounded-lg text-xs {{#if active}}text-brand-700 font-semibold{{else}}text-slate-500{{/if}}">└ {{title}}</a>
                      {{/each}}
                    </div>
                    {{/if}}
                    {{/each}}
                  </div>
                </nav>
                {{/if}}
                """;

        return new PageWidgetDefinition(
                "site-nav",
                "Barra de Navegación",
                "Navegación",
                "Navegación jerárquica ordenada por orderIndex (desde raíz, nivel actual o menú personalizado).",
                "bars-3",
                List.of("hero", "sidebar", "footer"),
                defaults,
                List.of(
                        ConfigField.select("source", "Origen del menú", List.of("pages", "custom-menu")),
                        ConfigField.select("rootMode", "Punto de inicio (si origen = pages)", List.of("root", "current-root", "current-children", "current-siblings", "page-slug")),
                        ConfigField.pageSelect("rootPageSlug", "Página raíz (si modo = page-slug)", "plataforma"),
                        ConfigField.menuSelect("menuCode", "Menú personalizado (si origen = custom-menu)", "menu-principal"),
                        ConfigField.select("maxDepth", "Niveles de profundidad", List.of("1", "2", "3")),
                        ConfigField.select("orientation", "Orientación", List.of("horizontal", "vertical")),
                        ConfigField.text("title", "Título opcional (modo vertical)", "En esta sección"),
                        ConfigField.bool("showBrand", "Mostrar nombre del sitio"),
                        ConfigField.text("ctaLabel", "Texto botón CTA (opcional)", "Agendar cita"),
                        ConfigField.text("ctaUrl", "URL botón CTA (opcional)", "/public/sitio/contacto")
                ),
                List.of("site.name", "site.initial", "pageBasePath", "hasPages", "pages[].title", "pages[].url", "pages[].active", "pages[].activeBranch", "pages[].hasChildren", "pages[].children[]", "config.isVertical", "config.title", "config.showBrand", "config.ctaLabel", "config.ctaUrl"),
                template
        );
    }

    private PageWidgetDefinition breadcrumbsHeader() {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("homeLabel", "Inicio");
        defaults.put("showBreadcrumbs", true);
        defaults.put("showDescription", true);

        String template = """
                <header class="bg-white border border-slate-200 rounded-xl px-6 py-5 shadow-xs">
                  {{#if config.showBreadcrumbs}}
                  <nav aria-label="{{labels.breadcrumb}}" class="flex items-center gap-2 text-xs text-slate-500 mb-2">
                    <a href="{{pageBasePath}}" class="hover:text-brand-600 font-medium">{{config.homeLabel}}</a>
                    <span class="text-slate-300">/</span>
                    <span class="text-slate-800 font-semibold">{{page.title}}</span>
                  </nav>
                  {{/if}}
                  <h1 class="text-2xl sm:text-3xl font-extrabold text-slate-900 tracking-tight">{{page.title}}</h1>
                  {{#if config.showDescription}}
                    {{#if page.description}}
                    <p class="mt-2 text-sm sm:text-base text-slate-600 max-w-3xl">{{page.description}}</p>
                    {{/if}}
                  {{/if}}
                </header>
                """;

        return new PageWidgetDefinition(
                "breadcrumbs-header",
                "Breadcrumbs y Cabecera",
                "Navegación",
                "Muestra la ruta de navegación (migas de pan), el título y la descripción de la página actual.",
                "chevron-right",
                List.of("hero", "main"),
                defaults,
                List.of(
                        ConfigField.text("homeLabel", "Etiqueta de Inicio", "Inicio"),
                        ConfigField.bool("showBreadcrumbs", "Mostrar migas de pan"),
                        ConfigField.bool("showDescription", "Mostrar descripción de página")
                ),
                List.of("page.title", "page.description", "page.slug", "site.name", "pageBasePath", "config.homeLabel", "config.showBreadcrumbs", "config.showDescription"),
                template
        );
    }

    private PageWidgetDefinition siteFooter() {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("tagline", "");
        defaults.put("phone", "");
        defaults.put("email", "");
        defaults.put("address", "");
        defaults.put("showNavLinks", true);

        String template = """
                <footer class="bg-slate-900 text-slate-300 rounded-2xl px-6 sm:px-10 py-10">
                  <div class="grid grid-cols-1 md:grid-cols-3 gap-8">
                    <div>
                      <h3 class="text-white font-bold text-lg">{{site.name}}</h3>
                      {{#if config.tagline}}
                      <p class="mt-2 text-sm text-slate-400">{{config.tagline}}</p>
                      {{else}}
                        {{#if site.description}}
                        <p class="mt-2 text-sm text-slate-400">{{site.description}}</p>
                        {{/if}}
                      {{/if}}
                    </div>
                    {{#if config.showNavLinks}}
                    <div>
                      <h4 class="text-xs font-semibold uppercase tracking-wider text-slate-400 mb-3">{{labels.navigation}}</h4>
                      <ul class="space-y-2 text-sm">
                        {{#each pages}}
                        <li><a href="{{url}}" class="hover:text-white transition-colors">{{title}}</a></li>
                        {{/each}}
                      </ul>
                    </div>
                    {{/if}}
                    <div>
                      <h4 class="text-xs font-semibold uppercase tracking-wider text-slate-400 mb-3">{{labels.contactTitle}}</h4>
                      <ul class="space-y-2 text-sm text-slate-400">
                        {{#if config.phone}}<li>{{labels.phone}} {{config.phone}}</li>{{/if}}
                        {{#if config.email}}<li>{{labels.email}} {{config.email}}</li>{{/if}}
                        {{#if config.address}}<li>{{config.address}}</li>{{/if}}
                      </ul>
                    </div>
                  </div>
                  <div class="mt-8 pt-6 border-t border-slate-800 text-xs text-slate-500 flex flex-col sm:flex-row justify-between gap-2">
                    <span>© {{currentYear}} {{site.name}}. {{labels.rights}}</span>
                    <span>{{labels.poweredBy}} {{#if config.brandUrl}}<a href="{{config.brandUrl}}" target="_blank" rel="noopener nofollow" class="underline hover:text-white">BlockTics</a>{{else}}BlockTics{{/if}}</span>
                  </div>
                </footer>
                """;

        return new PageWidgetDefinition(
                "site-footer",
                "Pie de Página (Footer)",
                "Navegación",
                "Footer institucional con enlaces dinámicos de navegación. Para bloques editoriales adicionales usa Estructura + Plantilla.",
                "rectangle-group",
                List.of("footer"),
                defaults,
                List.of(
                        ConfigField.text("tagline", "Frase institucional", "Excelencia y confianza"),
                        ConfigField.text("phone", "Teléfono", "+57 300 000 0000"),
                        ConfigField.text("email", "Correo", "contacto@ejemplo.com"),
                        ConfigField.text("address", "Dirección", "Calle 100 # 15-20, Bogotá"),
                        ConfigField.bool("showNavLinks", "Mostrar enlaces de páginas")
                ),
                List.of("site.name", "site.description", "pages[].title", "pages[].url", "currentYear", "config.tagline", "config.phone", "config.email", "config.address", "config.showNavLinks"),
                template
        );
    }
}
