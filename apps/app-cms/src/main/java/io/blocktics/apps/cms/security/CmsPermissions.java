package io.blocktics.apps.cms.security;

import io.blocktics.platform.security.PermissionContribution;
import io.blocktics.platform.security.PermissionDefinition;
import org.springframework.stereotype.Component;

import java.util.List;

import static io.blocktics.platform.security.PermissionDefinition.instance;
import static io.blocktics.platform.security.PermissionDefinition.site;

/**
 * Permisos del CMS (ADR-0057). Lo que se edita dentro de un sitio (páginas, contenido, menús, apariencia)
 * se puede dar por sitio; las piezas compartidas entre sitios (estructuras, plantillas, componentes y la
 * gestión de sitios) solo desde un rol global.
 */
@Component
public class CmsPermissions implements PermissionContribution {

    private static final String PAGES = "Sitios: páginas y contenido";
    private static final String DESIGN = "Sitios: diseño y navegación";
    private static final String MODELS = "Sitios: modelos y plantillas";

    @Override
    public List<PermissionDefinition> permissions() {
        return List.of(
            site("cms:pages:read", PAGES, "Ver páginas", null),
            site("cms:pages:write", PAGES, "Crear, editar y ordenar páginas", null),
            site("cms:pages:delete", PAGES, "Eliminar páginas", null),
            site("cms:content:read", PAGES, "Ver contenido", null),
            site("cms:content:write", PAGES, "Crear y editar contenido", null),
            site("cms:content:publish", PAGES, "Publicar contenido", null),
            site("cms:content:delete", PAGES, "Eliminar contenido", null),
            site("cms:media:manage", PAGES, "Subir y editar documentos y multimedia", null),
            site("cms:menus:manage", DESIGN, "Editar menús", null),
            site("cms:themes:manage", DESIGN, "Editar la apariencia del sitio", "Colores, tipografía, logo y CSS avanzado."),
            instance("cms:sites:read", DESIGN, "Ver la lista de sitios", null),
            instance("cms:sites:manage", DESIGN, "Crear y configurar sitios", null),
            instance("cms:structures:read", MODELS, "Ver estructuras", null),
            instance("cms:structures:write", MODELS, "Crear y editar estructuras", null),
            instance("cms:structures:delete", MODELS, "Eliminar estructuras", null),
            instance("cms:templates:read", MODELS, "Ver plantillas", "Plantillas de contenido, de visualización y de página."),
            instance("cms:templates:write", MODELS, "Crear y editar plantillas de contenido y de visualización", null),
            instance("cms:templates:delete", MODELS, "Eliminar plantillas de contenido",
                "También regenerar las plantillas incluidas."),
            instance("cms:page-templates:write", MODELS, "Crear y editar plantillas de página", null),
            instance("cms:components:read", MODELS, "Ver componentes", null),
            instance("cms:components:write", MODELS, "Crear y editar componentes", null),
            instance("cms:components:delete", MODELS, "Eliminar componentes", null)
        );
    }
}
