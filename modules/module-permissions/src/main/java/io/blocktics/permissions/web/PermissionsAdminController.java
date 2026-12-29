package io.blocktics.permissions.web;

import io.blocktics.auth.domain.Permission;
import io.blocktics.auth.domain.Role;
import io.blocktics.permissions.service.PermissionFacade;
import io.blocktics.permissions.service.RoleAccess;
import io.blocktics.permissions.service.RoleValidationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/admin/permissions")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
public class PermissionsAdminController {

    private static final Logger log = LoggerFactory.getLogger(PermissionsAdminController.class);
    private static final String GENERIC_ERROR = "No se pudo completar la operación. Inténtalo de nuevo o revisa los logs del servidor.";
    private static final String REDIRECT_LIST = "redirect:/admin/permissions";

    private final PermissionFacade permissionFacade;

    public PermissionsAdminController(PermissionFacade permissionFacade) {
        this.permissionFacade = permissionFacade;
    }

    @GetMapping
    public String list(@RequestParam(required = false, defaultValue = "GLOBAL") String scope, Model model) {
        Role.RoleScope activeScope = parseScope(scope);
        List<Role> globalRoles = permissionFacade.findRolesByScope(Role.RoleScope.GLOBAL);
        List<Role> siteRoles = permissionFacade.findRolesByScope(Role.RoleScope.SITE);

        model.addAttribute("activeScope", activeScope.name());
        model.addAttribute("roles", activeScope == Role.RoleScope.SITE ? siteRoles : globalRoles);
        model.addAttribute("globalRoleCount", globalRoles.size());
        model.addAttribute("siteRoleCount", siteRoles.size());
        model.addAttribute("totalPermissionsCount", permissionFacade.findAllPermissions().size());
        model.addAttribute("access", permissionFacade.currentAccess());
        return "permissions/list";
    }

    @GetMapping("/roles/new")
    public String newRoleForm(@RequestParam(required = false, defaultValue = "GLOBAL") String scope,
                              Model model,
                              RedirectAttributes redirectAttrs) {
        RoleAccess access = permissionFacade.currentAccess();
        Role.RoleScope resolvedScope = parseScope(scope);
        if (!access.canCreate()) {
            redirectAttrs.addFlashAttribute("errorMessage", "No tiene permisos para crear roles.");
            return redirectToScope(resolvedScope);
        }
        Role role = new Role();
        role.setScope(resolvedScope);
        role.setLevel(Math.min(PermissionFacade.DEFAULT_CUSTOM_LEVEL, access.getMaxLevel()));
        populateForm(model, role,
                resolvedScope == Role.RoleScope.SITE ? "Nuevo rol de sitio" : "Nuevo rol global",
                "/admin/permissions/roles", false);
        return "permissions/role-form";
    }

    @PostMapping("/roles")
    public String createRole(@RequestParam String name,
                             @RequestParam(required = false) String description,
                             @RequestParam(required = false) Integer level,
                             @RequestParam(required = false, defaultValue = "GLOBAL") String scope,
                             @RequestParam(required = false) List<UUID> permissionIds,
                             RedirectAttributes redirectAttrs) {
        Role.RoleScope resolvedScope = parseScope(scope);
        try {
            Role created = permissionFacade.createRole(name, description, level, resolvedScope, permissionIds);
            redirectAttrs.addFlashAttribute("successMessage",
                    "Rol creado: " + created.getName() + ". Ahora puedes configurar sus permisos.");
            return "redirect:/admin/permissions/roles/" + created.getId() + "/permissions";
        } catch (RoleValidationException e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/permissions/roles/new?scope=" + resolvedScope.name();
        } catch (DataIntegrityViolationException e) {
            log.warn("Conflicto de integridad creando rol: {}", e.getClass().getSimpleName());
            redirectAttrs.addFlashAttribute("errorMessage", "Ya existe un rol con ese nombre.");
            return "redirect:/admin/permissions/roles/new?scope=" + resolvedScope.name();
        } catch (RuntimeException e) {
            log.error("Error creando rol", e);
            redirectAttrs.addFlashAttribute("errorMessage", GENERIC_ERROR);
        }
        return redirectToScope(resolvedScope);
    }

    @GetMapping("/roles/{id}/edit")
    public String editRoleForm(@PathVariable UUID id, Model model, RedirectAttributes redirectAttrs) {
        Role role = permissionFacade.findRoleById(id).orElse(null);
        if (role == null) {
            redirectAttrs.addFlashAttribute("errorMessage", "Rol no encontrado.");
            return REDIRECT_LIST;
        }
        if (role.isSuperAdmin()) {
            redirectAttrs.addFlashAttribute("errorMessage", "El rol SUPER_ADMIN no se puede modificar.");
            return redirectToScope(role.getScope());
        }
        if (!permissionFacade.currentAccess().canEdit(role)) {
            redirectAttrs.addFlashAttribute("errorMessage", role.isSystemRole()
                ? "Solo un SUPER_ADMIN puede modificar los roles del sistema."
                : "No puede modificar un rol de nivel igual o superior al suyo.");
            return redirectToScope(role.getScope());
        }
        populateForm(model, role, "Editar rol " + role.getName(),
                     "/admin/permissions/roles/" + id, true);
        return "permissions/role-form";
    }

    @PostMapping("/roles/{id}")
    public String updateRole(@PathVariable UUID id,
                             @RequestParam(required = false) String description,
                             @RequestParam(required = false) Integer level,
                             RedirectAttributes redirectAttrs) {
        try {
            Role updated = permissionFacade.updateRoleDetails(id, description, level);
            redirectAttrs.addFlashAttribute("successMessage", "Rol actualizado: " + updated.getName());
            return redirectToScope(updated.getScope());
        } catch (RoleValidationException e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/permissions/roles/" + id + "/edit";
        } catch (RuntimeException e) {
            log.error("Error actualizando rol {}", id, e);
            redirectAttrs.addFlashAttribute("errorMessage", GENERIC_ERROR);
        }
        return REDIRECT_LIST;
    }

    /**
     * Vista dedicada para consultar y definir los permisos asignados a un rol concreto,
     * agrupados por módulo/recurso.
     */
    @GetMapping("/roles/{id}/permissions")
    public String rolePermissionsView(@PathVariable UUID id, Model model, RedirectAttributes redirectAttrs) {
        Role role = permissionFacade.findRoleById(id).orElse(null);
        if (role == null) {
            redirectAttrs.addFlashAttribute("errorMessage", "Rol no encontrado.");
            return REDIRECT_LIST;
        }
        RoleAccess access = permissionFacade.currentAccess();
        boolean canEdit = access.canEdit(role);

        List<Permission> visiblePermissions = canEdit
                ? permissionFacade.findGrantablePermissions()
                : permissionFacade.findAllPermissions();
        if (role.isSiteRole()) {
            // ADR-0057 §8: un rol de sitio solo puede dar permisos con alcance SITE
            visiblePermissions = visiblePermissions.stream().filter(Permission::isGrantableBySite).toList();
        }
        Map<String, List<Permission>> permissionsByResource =
                permissionFacade.groupPermissionsByResource(visiblePermissions);

        Set<UUID> selectedPermissionIds = role.getPermissions().stream()
                .map(Permission::getId)
                .collect(Collectors.toSet());

        model.addAttribute("role", role);
        model.addAttribute("canEdit", canEdit);
        model.addAttribute("superAdminActor", access.isSuperAdmin());
        model.addAttribute("permissionsByResource", permissionsByResource);
        model.addAttribute("selectedPermissionIds", selectedPermissionIds);
        model.addAttribute("totalPermissions", visiblePermissions.size());
        return "permissions/role-permissions";
    }

    @PostMapping("/roles/{id}/permissions")
    public String saveRolePermissions(@PathVariable UUID id,
                                      @RequestParam(required = false) List<UUID> permissionIds,
                                      RedirectAttributes redirectAttrs) {
        try {
            Role updated = permissionFacade.updateRolePermissions(id, permissionIds);
            redirectAttrs.addFlashAttribute("successMessage",
                    "Permisos actualizados para el rol " + updated.getName()
                            + " (" + updated.getPermissions().size() + " asignados).");
            return "redirect:/admin/permissions/roles/" + id + "/permissions";
        } catch (RoleValidationException e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/permissions/roles/" + id + "/permissions";
        } catch (RuntimeException e) {
            log.error("Error actualizando permisos del rol {}", id, e);
            redirectAttrs.addFlashAttribute("errorMessage", GENERIC_ERROR);
            return "redirect:/admin/permissions/roles/" + id + "/permissions";
        }
    }

    @PostMapping("/roles/{id}/delete")
    public String deleteRole(@PathVariable UUID id,
                             @RequestParam(required = false, defaultValue = "GLOBAL") String scope,
                             RedirectAttributes redirectAttrs) {
        try {
            permissionFacade.deleteRole(id);
            redirectAttrs.addFlashAttribute("successMessage", "Rol eliminado.");
        } catch (RoleValidationException e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        } catch (RuntimeException e) {
            log.error("Error eliminando rol {}", id, e);
            redirectAttrs.addFlashAttribute("errorMessage", GENERIC_ERROR);
        }
        return redirectToScope(parseScope(scope));
    }

    private void populateForm(Model model, Role role, String pageTitle, String formAction, boolean editing) {
        RoleAccess access = permissionFacade.currentAccess();
        model.addAttribute("role", role);
        model.addAttribute("pageTitle", pageTitle);
        model.addAttribute("formAction", formAction);
        model.addAttribute("editing", editing);
        model.addAttribute("levelEditable", !role.isSystemRole());
        model.addAttribute("maxLevel", access.getMaxLevel());
        model.addAttribute("superAdminActor", access.isSuperAdmin());
    }

    private Role.RoleScope parseScope(String raw) {
        if (raw != null && "SITE".equalsIgnoreCase(raw.trim())) {
            return Role.RoleScope.SITE;
        }
        return Role.RoleScope.GLOBAL;
    }

    private String redirectToScope(Role.RoleScope scope) {
        return "redirect:/admin/permissions?scope=" + (scope != null ? scope.name() : Role.RoleScope.GLOBAL.name());
    }
}
