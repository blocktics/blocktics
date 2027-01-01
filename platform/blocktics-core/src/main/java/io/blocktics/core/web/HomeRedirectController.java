package io.blocktics.core.web;

import io.blocktics.auth.domain.User;
import io.blocktics.auth.domain.UserSiteRole;
import io.blocktics.auth.repository.UserSiteRoleRepository;
import io.blocktics.auth.security.PanelAccess;
import io.blocktics.platform.api.SiteContextProvider;
import io.blocktics.platform.api.SiteSummary;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Destino después de iniciar sesión (ADR-0057 fase 3).
 *
 * <ul>
 *   <li>El equipo de la plataforma (ADMIN, SUPER_ADMIN, EDITOR, VIEWER) va a {@code /admin/dashboard}.</li>
 *   <li>Quien tiene permisos globales sin ser del equipo (p. ej. Gerencia) va al área privada del sitio principal si
 *       esta tiene diseño de aplicación ({@code theme.privateLayout = app}); si no, al panel.</li>
 *   <li>Quien solo tiene roles de sitio va a las páginas privadas de su sitio (el primero por nombre si
 *       tiene varios).</li>
 *   <li>Cualquier otro, a la portada.</li>
 * </ul>
 */
@Controller
public class HomeRedirectController {

    public static final String PATH = "/inicio";

    private final UserSiteRoleRepository userSiteRoleRepository;
    private final ObjectProvider<SiteContextProvider> siteContextProvider;
    private org.springframework.beans.factory.ObjectProvider<io.blocktics.platform.api.LoginBrandingProvider> branding;

    private static final java.util.Set<String> TEAM_ROLES =
        java.util.Set.of("ROLE_SUPER_ADMIN", "ROLE_ADMIN", "ROLE_EDITOR", "ROLE_VIEWER");

    public HomeRedirectController(UserSiteRoleRepository userSiteRoleRepository,
                                  ObjectProvider<SiteContextProvider> siteContextProvider) {
        this.userSiteRoleRepository = userSiteRoleRepository;
        this.siteContextProvider = siteContextProvider;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setBranding(org.springframework.beans.factory.ObjectProvider<io.blocktics.platform.api.LoginBrandingProvider> branding) {
        this.branding = branding;
    }

    @GetMapping(PATH)
    public String home(Authentication authentication, jakarta.servlet.http.HttpServletRequest request) {
        return home(authentication, request != null ? request.getServerName() : null);
    }

    public String home(Authentication authentication) {
        return home(authentication, (String) null);
    }

    String home(Authentication authentication, String host) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return "redirect:/login";
        }
        if (PanelAccess.canEnter(authentication.getAuthorities())) {
            boolean team = authentication.getAuthorities().stream().anyMatch(a -> TEAM_ROLES.contains(a.getAuthority()));
            if (!team) {
                Optional<String> privateArea = mainPrivateArea(host);
                if (privateArea.isPresent()) return "redirect:" + privateArea.get();
            }
            return "redirect:/admin/dashboard";
        }
        return firstSiteWithRole(authentication)
            .map(code -> "redirect:/private/" + code)
            .orElse("redirect:/");
    }

    /** {@code /private/<código>} del sitio principal (o del host) cuando su área privada es una aplicación. */
    private Optional<String> mainPrivateArea(String host) {
        io.blocktics.platform.api.LoginBrandingProvider provider = branding != null ? branding.getIfAvailable() : null;
        if (provider == null) return Optional.empty();
        try {
            return provider.forHost(host)
                .filter(io.blocktics.platform.api.LoginBrandingProvider.Branding::privateApp)
                .map(io.blocktics.platform.api.LoginBrandingProvider.Branding::publicUrl)
                .filter(u -> u != null && u.startsWith("/public/"))
                .map(u -> "/private/" + u.substring("/public/".length()));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private Optional<String> firstSiteWithRole(Authentication authentication) {
        if (!(authentication.getPrincipal() instanceof User user) || user.getId() == null
                || user.getInstance() == null) {
            return Optional.empty();
        }
        UUID instanceId = user.getInstance().getId();
        Set<UUID> siteIds = userSiteRoleRepository.findByUserIdAndInstanceId(user.getId(), instanceId).stream()
            .map(UserSiteRole::getSiteId)
            .collect(Collectors.toSet());
        SiteContextProvider provider = siteContextProvider.getIfAvailable();
        if (siteIds.isEmpty() || provider == null) {
            return Optional.empty();
        }
        List<SiteSummary> sites = provider.findSitesForInstance(instanceId);
        return sites.stream()
            .filter(site -> !site.isGlobal() && siteIds.contains(site.id()) && site.code() != null)
            .sorted(Comparator.comparing(SiteSummary::name, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
            .map(SiteSummary::code)
            .findFirst();
    }
}
