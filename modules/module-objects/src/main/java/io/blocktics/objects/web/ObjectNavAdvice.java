package io.blocktics.objects.web;

import io.blocktics.platform.security.AccessService;
import io.blocktics.platform.security.PermissionNames;
import org.springframework.beans.factory.annotation.Autowired;

import io.blocktics.objects.dashboard.DashboardService;
import io.blocktics.objects.domain.ObjectDefinition;
import io.blocktics.objects.service.ObjectDefinitionService;
import io.blocktics.objects.view.AdminView;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.util.ArrayList;
import java.util.List;

/**
 * Entradas de «Gestión del Sitio» para los objetos cuya vista de gestión pide aparecer en el menú
 * (por ejemplo «Pedidos» y «Productos»), para que el equipo los encuentre sin pasar por Objetos Dinámicos.
 */
@ControllerAdvice
public class ObjectNavAdvice {

    /** Entrada del menú: texto, ruta y si es la página actual. */
    public record ObjectNavItem(String label, String href, boolean active) {}

    private final ObjectDefinitionService definitionService;
    private final DashboardService dashboardService;

    private AccessService access;

    public ObjectNavAdvice(ObjectDefinitionService definitionService, DashboardService dashboardService) {
        this.definitionService = definitionService;
        this.dashboardService = dashboardService;
    }

    @Autowired(required = false)
    void setAccess(AccessService access) {
        this.access = access;
    }

    /** ADR-0057: la entrada aparece si tiene el permiso en un rol global o en algún sitio. */
    private boolean canSomewhere(String permission) {
        if (access == null) return false;
        return access.can(permission) || !access.sitesWhere(permission).isEmpty();
    }

    @ModelAttribute("objectNavItems")
    public List<ObjectNavItem> objectNavItems(HttpServletRequest request, Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || request == null) return List.of();
        String uri = request.getRequestURI();
        if (uri == null || !uri.startsWith("/admin") || "XMLHttpRequest".equals(request.getHeader("X-Requested-With"))
                || request.getHeader("HX-Request") != null) {
            return List.of();
        }
        List<ObjectNavItem> items = new ArrayList<>();
        try {
            // Tableros marcados para el menú, primero (suelen ser la página de inicio del equipo).
            dashboardService.findAll().stream()
                .filter(d -> d.isMenu())
                .filter(d -> PermissionNames.isValidSegment(d.getCode())
                    && canSomewhere(PermissionNames.dashboardView(d.getCode())))
                .forEach(d -> {
                    String href = "/admin/dashboards/" + d.getId();
                    items.add(new ObjectNavItem(d.getName(), href, uri.equals(href)));
                });
        } catch (Exception e) {
            // sin tableros: el menú sigue con los objetos
        }
        try {
            definitionService.findAll().stream()
                .filter(ObjectDefinition::isPublished)
                .filter(def -> AdminView.of(def.getAdminView()).menu())
                .filter(def -> PermissionNames.isValidSegment(def.getCode())
                    && canSomewhere(PermissionNames.object(def.getCode(), "read")))
                .map(def -> {
                    AdminView view = AdminView.of(def.getAdminView());
                    String href = "/admin/objects/" + def.getCode() + "/entries";
                    String label = !view.menuLabel().isEmpty() ? view.menuLabel() : def.getPluralName();
                    return new ObjectNavItem(label, href, uri.startsWith(href));
                })
                .forEach(items::add);
        } catch (Exception e) {
            // Sin instancia activa (o cualquier fallo): el menú sigue sin estas entradas.
        }
        return items;
    }
}
