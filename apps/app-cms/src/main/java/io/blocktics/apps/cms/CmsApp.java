package io.blocktics.apps.cms;

import io.blocktics.platform.app.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@ConditionalOnProperty(prefix = "blocktics.features.cms", name = "enabled", havingValue = "true", matchIfMissing = true)
public class CmsApp implements PlatformApp {

    private static final Logger log = LoggerFactory.getLogger(CmsApp.class);

    @Override
    public AppDescriptor descriptor() {
        return AppDescriptor.bundled("cms", "1.0.0", "CMS",
            "Gestión de páginas, contenido y sitios",
            new String[]{"content-management"});
    }

    @Override
    public List<RouteDefinition> routes() {
        return List.of(
            RouteDefinition.prefix("/admin/cms"),
            RouteDefinition.publicPrefix("/api/v1/cms")
        );
    }

    @Override
    public List<Permission> permissions() {
        return List.of(
            Permission.of("cms:pages:read"),
            Permission.of("cms:pages:write"),
            Permission.of("cms:content:read"),
            Permission.of("cms:content:write"),
            Permission.of("cms:content:publish"),
            Permission.of("cms:structures:read"),
            Permission.of("cms:structures:write"),
            Permission.of("cms:templates:read"),
            Permission.of("cms:templates:write"),
            Permission.of("cms:components:read"),
            Permission.of("cms:components:write"),
            Permission.of("cms:sites:manage"),
            Permission.of("cms:menus:manage"),
            Permission.of("cms:themes:manage")
        );
    }

    @Override
    public void onInstall(AppContext ctx) {
        // Las migraciones Flyway ya crean las tablas pages, contents, sites, page_types
        // No se requiere acción adicional en onInstall
    }

    @Override
    public List<NavContribution> navigation() {
        return List.of(
            NavContribution.secured("Páginas", "document-text", "/admin/cms/pages", 10, "cms:pages:read"),
            NavContribution.secured("Contenido", "pencil-square", "/admin/cms/content", 20, "cms:content:read"),
            NavContribution.secured("Documentos y Multimedia", "photo", "/admin/cms/media", 21, "cms:media:manage"),
            NavContribution.secured("Menús", "bars-3", "/admin/cms/menus", 22, "cms:menus:manage"),
            NavContribution.secured("Apariencia", "paint-brush", "/admin/cms/appearance", 24, "cms:themes:manage"),
            // Herramientas técnicas, plegadas en un grupo aparte (ADR-0056)
            NavContribution.secured("Estructuras", "rectangle-stack", "/admin/cms/structures", 60, "cms:structures:read")
                .inGroup(NavContribution.GROUP_MODELS),
            NavContribution.secured("Plantillas de contenido", "document-duplicate", "/admin/cms/content-templates", 61, "cms:templates:read")
                .inGroup(NavContribution.GROUP_MODELS),
            NavContribution.secured("Plantillas de visualización", "code-bracket", "/admin/cms/display-templates", 62, "cms:templates:read")
                .inGroup(NavContribution.GROUP_MODELS),
            NavContribution.secured("Plantillas de página", "squares-2x2", "/admin/cms/templates", 63, "cms:templates:read")
                .inGroup(NavContribution.GROUP_MODELS),
            NavContribution.secured("Componentes", "puzzle-piece", "/admin/cms/components", 64, "cms:components:read")
                .inGroup(NavContribution.GROUP_MODELS),
            NavContribution.controlPanel("Sitios", "globe-alt", "/admin/cms/sites", 5, "cms:sites:read"),
            NavContribution.controlPanel("Documentos y Multimedia", "photo", "/admin/cms/media/global", 6, "cms:media:manage")
        );
    }

    @Override
    public List<SlotContribution> widgets() {
        return List.of(
            SlotContribution.secured("dashboard.widgets", "/admin/cms/widgets/visits", 5, "cms:pages:read"),
            SlotContribution.secured("dashboard.widgets", "/admin/cms/widgets/recent", 6, "cms:pages:read"),
            SlotContribution.secured("dashboard.widgets", "/admin/cms/widgets/stats", 10, "cms:pages:read")
        );
    }

    @Override
    public void onUninstall(AppContext ctx) {
        log.info("CMS app desinstalando para instancia — aplicando soft-delete sobre páginas, contenido y sitios. Los datos quedan archivados y recuperables.");
    }
}
