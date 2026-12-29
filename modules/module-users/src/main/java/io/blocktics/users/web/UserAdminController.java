package io.blocktics.users.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import io.blocktics.auth.domain.User;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.SiteContextProvider;
import io.blocktics.platform.api.SiteSummary;
import io.blocktics.users.dto.UserDto;
import io.blocktics.users.service.UserManagementService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Controller
@RequestMapping("/admin/users")
@PreAuthorize("@access.can('user:read')")
public class UserAdminController {

    private static final Logger log = LoggerFactory.getLogger(UserAdminController.class);

    private final UserManagementService userManagementService;
    private final PlatformAPI platformAPI;
    private final SiteContextProvider siteContextProvider;

    public UserAdminController(UserManagementService userManagementService, PlatformAPI platformAPI) {
        this(userManagementService, platformAPI, (SiteContextProvider) null);
    }

    @Autowired
    public UserAdminController(UserManagementService userManagementService,
                               PlatformAPI platformAPI,
                               ObjectProvider<SiteContextProvider> siteContextProvider) {
        this(userManagementService, platformAPI, siteContextProvider != null ? siteContextProvider.getIfAvailable() : null);
    }

    public UserAdminController(UserManagementService userManagementService,
                               PlatformAPI platformAPI,
                               SiteContextProvider siteContextProvider) {
        this.userManagementService = userManagementService;
        this.platformAPI = platformAPI;
        this.siteContextProvider = siteContextProvider;
    }

    private io.blocktics.platform.security.EffectiveAccessQuery effectiveAccess;

    /** ADR-0057 §8: ficha de acceso efectivo (la da el módulo de permisos si está instalado). */
    @Autowired(required = false)
    void setEffectiveAccess(io.blocktics.platform.security.EffectiveAccessQuery effectiveAccess) {
        this.effectiveAccess = effectiveAccess;
    }

    @GetMapping
    public String list(Model model) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        List<UserDto> users = userManagementService.findByInstance(instanceId);
        model.addAttribute("users", users);
        return "users/list";
    }

    @PreAuthorize("@access.can('user:create')")
    @GetMapping("/new")
    public String newForm(Model model) {
        model.addAttribute("user", new UserDto());
        model.addAttribute("allRoles", userManagementService.findAssignableRoles());
        model.addAttribute("statuses", User.UserStatus.values());
        model.addAttribute("pageTitle", "Nuevo usuario");
        model.addAttribute("formAction", "/admin/users");
        return "users/form";
    }

    @PreAuthorize("@access.can('user:create')")
    @PostMapping
    public String create(@ModelAttribute UserDto dto, RedirectAttributes redirectAttrs) {
        try {
            userManagementService.create(dto);
            redirectAttrs.addFlashAttribute("successMessage", "Usuario creado correctamente.");
        } catch (Exception e) {
            log.error("Error creando usuario: {}", e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/users";
    }

    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable UUID id, Model model) {
        return userManagementService.findById(id).map(user -> {
            UUID instanceId = platformAPI.currentTenant().instanceId();
            List<SiteSummary> instanceSites = siteContextProvider != null
                    ? siteContextProvider.findSitesForInstance(instanceId)
                    : List.of();
            Map<UUID, String> siteNamesById = new LinkedHashMap<>();
            for (SiteSummary s : instanceSites) {
                siteNamesById.put(s.id(), s.name() + " (/" + s.code() + ")");
            }

            model.addAttribute("user", user);
            model.addAttribute("allRoles", userManagementService.findAssignableRoles());
            model.addAttribute("siteRoles", userManagementService.findAssignableSiteRoles());
            model.addAttribute("instanceSites", instanceSites);
            model.addAttribute("siteNamesById", siteNamesById);
            model.addAttribute("userSiteRoles", userManagementService.findSiteRolesForUser(id));
            model.addAttribute("effectiveAccess", effectiveAccess != null ? effectiveAccess.forUser(id) : null);
            model.addAttribute("passkeys", userManagementService.findPasskeys(id));
            model.addAttribute("statuses", User.UserStatus.values());
            model.addAttribute("pageTitle", "Editar: " + user.getUsername());
            model.addAttribute("formAction", "/admin/users/" + id);
            return "users/form";
        }).orElse("redirect:/admin/users");
    }

    @PreAuthorize("@access.can('user:update')")
    @PostMapping("/{id}/site-roles")
    public String assignSiteRole(@PathVariable UUID id,
                                 @RequestParam UUID siteId,
                                 @RequestParam UUID roleId,
                                 RedirectAttributes redirectAttrs) {
        try {
            userManagementService.assignSiteRole(id, siteId, roleId);
            redirectAttrs.addFlashAttribute("successMessage", "Rol de sitio asignado correctamente.");
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/users/" + id + "/edit";
    }

    @PreAuthorize("@access.can('user:update')")
    @PostMapping("/{id}/site-roles/{assignmentId}/delete")
    public String removeSiteRole(@PathVariable UUID id,
                                 @PathVariable UUID assignmentId,
                                 RedirectAttributes redirectAttrs) {
        try {
            userManagementService.removeSiteRole(id, assignmentId);
            redirectAttrs.addFlashAttribute("successMessage", "Rol de sitio removido.");
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/users/" + id + "/edit";
    }

    @PreAuthorize("@access.can('user:update')")
    @PostMapping("/{id}/passkeys/{passkeyId}/delete")
    public String removePasskey(@PathVariable UUID id, @PathVariable UUID passkeyId, @AuthenticationPrincipal User admin,
                                HttpServletRequest request, RedirectAttributes redirectAttrs) {
        try {
            userManagementService.removePasskey(id, passkeyId, admin != null ? admin.getId() : null,
                request.getRemoteAddr(), request.getHeader("User-Agent"));
            redirectAttrs.addFlashAttribute("successMessage", "Passkey quitada. Ya no sirve para entrar.");
        } catch (IllegalArgumentException e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/users/" + id + "/edit";
    }

    @PreAuthorize("@access.can('user:update')")
    @PostMapping("/{id}")
    public String update(@PathVariable UUID id,
                          @ModelAttribute UserDto dto,
                          RedirectAttributes redirectAttrs) {
        try {
            userManagementService.update(id, dto);
            redirectAttrs.addFlashAttribute("successMessage", "Usuario actualizado correctamente.");
        } catch (Exception e) {
            log.error("Error actualizando usuario {}: {}", id, e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/users";
    }

    @PreAuthorize("@access.can('user:update')")
    @PostMapping("/{id}/activate")
    public String activate(@PathVariable UUID id, RedirectAttributes redirectAttrs) {
        userManagementService.changeStatus(id, User.UserStatus.ACTIVE);
        redirectAttrs.addFlashAttribute("successMessage", "Usuario activado.");
        return "redirect:/admin/users";
    }

    @PreAuthorize("@access.can('user:update')")
    @PostMapping("/{id}/deactivate")
    public String deactivate(@PathVariable UUID id, RedirectAttributes redirectAttrs) {
        userManagementService.changeStatus(id, User.UserStatus.INACTIVE);
        redirectAttrs.addFlashAttribute("successMessage", "Usuario desactivado.");
        return "redirect:/admin/users";
    }

    @PreAuthorize("@access.can('user:delete')")
    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirectAttrs) {
        try {
            userManagementService.delete(id);
            redirectAttrs.addFlashAttribute("successMessage", "Usuario eliminado.");
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/users";
    }
}
