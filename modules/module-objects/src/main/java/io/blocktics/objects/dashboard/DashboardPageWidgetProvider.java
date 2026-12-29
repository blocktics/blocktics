package io.blocktics.objects.dashboard;

import io.blocktics.objects.domain.Dashboard;
import io.blocktics.platform.api.SiteContextProvider;
import io.blocktics.platform.security.AccessService;
import io.blocktics.platform.security.PermissionNames;
import io.blocktics.platform.widget.PageWidgetDefinition;
import io.blocktics.platform.widget.PageWidgetDefinition.ConfigField;
import io.blocktics.platform.widget.PageWidgetProvider;
import io.blocktics.platform.widget.PageWidgetRenderContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.thymeleaf.ITemplateEngine;
import org.thymeleaf.context.Context;
import org.springframework.web.util.HtmlUtils;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Widget de página «Tablero» (ADR-0057 fase 3): muestra un tablero en una página del sitio, para que el
 * personal de una marca lo vea sin entrar al panel.
 *
 * <ul>
 *   <li>Exige {@code dashboards:{código}:view}. Un tablero global, con rol global; uno por sitio, en el sitio
 *       de la página. Sin permiso (o sin sesión) muestra un aviso y ningún dato.</li>
 *   <li>Usa el mismo fragmento que el panel ({@code dashboards/fragments/grid}), sin botones de edición y sin
 *       enlaces a los registros (llevarían al panel).</li>
 * </ul>
 */
@Component
public class DashboardPageWidgetProvider implements PageWidgetProvider {

    public static final String WIDGET_CODE = "dashboard";
    static final String HTML_KEY = "dashboardHtml";
    static final String NO_ACCESS =
        "<div class=\"rounded-lg border border-gray-200 bg-gray-50 px-4 py-6 text-center text-sm text-gray-500\">"
        + "No tienes acceso a este tablero.</div>";

    private static final Logger log = LoggerFactory.getLogger(DashboardPageWidgetProvider.class);

    private final DashboardService service;
    private final ITemplateEngine templateEngine;
    private final ObjectProvider<SiteContextProvider> siteContextProvider;
    private final ZoneId zone;
    private AccessService access;

    public DashboardPageWidgetProvider(DashboardService service,
                                       ITemplateEngine templateEngine,
                                       ObjectProvider<SiteContextProvider> siteContextProvider,
                                       @Value("${blocktics.objects.admin-timezone:America/Bogota}") String zoneId) {
        this.service = service;
        this.templateEngine = templateEngine;
        this.siteContextProvider = siteContextProvider;
        ZoneId z;
        try {
            z = ZoneId.of(zoneId);
        } catch (Exception e) {
            z = ZoneId.of("America/Bogota");
        }
        this.zone = z;
    }

    @Autowired(required = false)
    void setAccess(AccessService access) {
        this.access = access;
    }

    @Override
    public int order() {
        return 60;
    }

    @Override
    public List<PageWidgetDefinition> definitions() {
        return List.of(new PageWidgetDefinition(
            WIDGET_CODE,
            "Tablero",
            "Datos",
            "Muestra un tablero (cifras, gráficas y listas) a quien tenga permiso para verlo. Úsalo en páginas privadas.",
            "chart-bar",
            List.of("main"),
            Map.of("dashboardCode", "", "showTitle", true),
            List.of(
                ConfigField.text("dashboardCode", "Código del tablero", "mi-marca"),
                ConfigField.bool("showTitle", "Mostrar el nombre del tablero")),
            List.of(HTML_KEY),
            "{{{" + HTML_KEY + "}}}"));
    }

    @Override
    public void enrichContext(String widgetCode, PageWidgetRenderContext ctx, Map<String, Object> templateContext) {
        if (!WIDGET_CODE.equals(widgetCode)) return;
        templateContext.put(HTML_KEY, render(ctx));
    }

    String render(PageWidgetRenderContext ctx) {
        String code = ctx.configString("dashboardCode", "");
        Dashboard dashboard = service.findByCode(ctx.instanceId(), code).orElse(null);
        if (dashboard == null) {
            return ctx.authenticated() ? message("No se encontró el tablero «" + code + "».") : NO_ACCESS;
        }
        UUID siteId = dashboard.isGlobal() ? null : ctx.siteId();
        if (access == null || !access.can(PermissionNames.dashboardView(dashboard.getCode()), siteId)) {
            return NO_ACCESS;
        }
        try {
            Map<String, String> siteNames = siteNames(dashboard.getInstanceId());
            List<DashboardService.BlockView> blocks = service.render(dashboard, siteId, siteNames, LocalDate.now(zone), zone.getId());
            Context context = new Context();
            context.setVariable("blocks", blocks);
            context.setVariable("canManage", false);
            context.setVariable("dashboardId", dashboard.getId());
            context.setVariable("linkRows", false);
            String grid = blocks.isEmpty()
                ? message("Este tablero aún no tiene bloques.")
                : templateEngine.process("dashboards/fragments/grid",
                    Set.of("grid"), context);
            boolean showTitle = !"false".equalsIgnoreCase(ctx.configString("showTitle", "true"));
            String header = showTitle
                ? "<h2 class=\"text-lg font-semibold text-gray-900 mb-3\">" + HtmlUtils.htmlEscape(dashboard.getName(), "UTF-8") + "</h2>"
                : "";
            return "<div class=\"bt-dashboard\">" + header + grid + "</div>";
        } catch (Exception e) {
            log.warn("Widget de tablero '{}': {}", dashboard.getCode(), e.toString());
            return message("No se pudo mostrar el tablero.");
        }
    }

    private Map<String, String> siteNames(UUID instanceId) {
        Map<String, String> names = new HashMap<>();
        SiteContextProvider provider = siteContextProvider.getIfAvailable();
        if (provider == null) return names;
        try {
            provider.findSitesForInstance(instanceId).forEach(s -> names.put(s.id().toString(), s.name()));
        } catch (Exception ignored) {
            // sin nombres de sitio, los grupos por sitio muestran el id
        }
        return names;
    }

    private static String message(String text) {
        return "<div class=\"rounded-lg border border-dashed border-gray-300 px-4 py-6 text-center text-sm text-gray-500\">"
            + HtmlUtils.htmlEscape(text, "UTF-8") + "</div>";
    }
}
