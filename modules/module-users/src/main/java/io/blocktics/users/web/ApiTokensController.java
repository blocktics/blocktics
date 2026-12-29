package io.blocktics.users.web;

import io.blocktics.auth.domain.User;
import io.blocktics.auth.passkey.PasskeyLoginConfigurer;
import io.blocktics.auth.service.PasswordConfirmation;
import io.blocktics.auth.service.PersonalApiTokenService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Sección de tokens de API del perfil (RULE-AUTH-010). Responde el fragmento y no redirige: así el valor del token solo
 * existe en esa respuesta y no pasa por la sesión.
 */
@Controller
@RequestMapping("/admin/profile/tokens")
@PreAuthorize("isAuthenticated()")
public class ApiTokensController {

    private static final String SECTION = "users/fragments/api-tokens :: section";

    private final PersonalApiTokenService tokens;
    private final PasswordConfirmation passwordConfirmation;

    public ApiTokensController(PersonalApiTokenService tokens, PasswordConfirmation passwordConfirmation) {
        this.tokens = tokens;
        this.passwordConfirmation = passwordConfirmation;
    }

    @GetMapping
    public String section(@AuthenticationPrincipal User user, HttpSession session, Model model) {
        model.addAttribute("scopes", tokens.availableScopes());
        model.addAttribute("tokens", tokens.listUserTokens(user.getInstance().getId(), user.getId()).stream()
            .filter(token -> !token.isRevoked() && token.getExpiresAt() != null).toList());
        model.addAttribute("now", OffsetDateTime.now());
        model.addAttribute("passkeyRecentlyUsed", PasskeyLoginConfigurer.isRecent(session, user));
        return SECTION;
    }

    @PostMapping
    public String create(@AuthenticationPrincipal User user, @RequestParam String name,
                         @RequestParam(required = false) List<String> scopes, @RequestParam Integer days,
                         @RequestParam(required = false) String password,
                         HttpServletRequest request, HttpSession session, Model model) {
        String ip = request.getRemoteAddr();
        String userAgent = request.getHeader("User-Agent");
        try {
            if (!PasskeyLoginConfigurer.isRecent(session, user)) {
                switch (passwordConfirmation.confirm(user, password, ip, userAgent)) {
                    case BLOCKED -> throw new IllegalArgumentException("Demasiados intentos. Espera 15 minutos.");
                    case WRONG -> throw new IllegalArgumentException("La contraseña no es correcta.");
                    case CONFIRMED -> { }
                }
            }
            model.addAttribute("created", tokens.createToken(user.getInstance().getId(), user.getId(), name, scopes,
                days, ip, userAgent));
        } catch (IllegalArgumentException e) {
            model.addAttribute("tokenError", e.getMessage());
        }
        return section(user, session, model);
    }

    @PostMapping("/{id}/revoke")
    public String revoke(@AuthenticationPrincipal User user, @PathVariable UUID id,
                         HttpServletRequest request, HttpSession session, Model model) {
        try {
            tokens.revokeToken(user.getInstance().getId(), user.getId(), id,
                request.getRemoteAddr(), request.getHeader("User-Agent"));
        } catch (IllegalArgumentException e) {
            model.addAttribute("tokenError", e.getMessage());
        }
        return section(user, session, model);
    }
}
