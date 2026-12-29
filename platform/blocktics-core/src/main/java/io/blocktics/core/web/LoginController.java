package io.blocktics.core.web;

import io.blocktics.auth.passkey.PasskeyService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class LoginController {

    private final org.springframework.beans.factory.ObjectProvider<io.blocktics.platform.api.LoginBrandingProvider> branding;
    private final PasskeyService passkeyService;

    public LoginController(org.springframework.beans.factory.ObjectProvider<io.blocktics.platform.api.LoginBrandingProvider> branding,
                           PasskeyService passkeyService) {
        this.branding = branding;
        this.passkeyService = passkeyService;
    }

    @GetMapping("/login")
    public String loginPage(
            Authentication authentication,
            @RequestParam(required = false) String error,
            @RequestParam(required = false) String logout,
            @RequestParam(required = false) String locked,
            @RequestParam(required = false) String expired,
            jakarta.servlet.http.HttpServletRequest request,
            Model model) {

        if (authentication != null && authentication.isAuthenticated()) {
            return "redirect:/inicio";
        }

        if (error != null) {
            model.addAttribute("errorMessage", "Credenciales inválidas. Verifica tu usuario y contraseña.");
        }
        if (locked != null) {
            model.addAttribute("errorMessage", "Cuenta bloqueada temporalmente por demasiados intentos fallidos. Inténtalo de nuevo más tarde.");
        }
        if (expired != null) {
            model.addAttribute("noticeMessage", "Tu sesión se cerró porque entraste desde otro dispositivo o navegador. Vuelve a iniciar sesión para continuar.");
        }
        if (logout != null) {
            model.addAttribute("logoutMessage", "Sesión cerrada correctamente.");
        }

        model.addAttribute("passkeysAvailable", passkeyService.isAvailableAt(request.getServerName()));

        // El token CSRF es perezoso y vive en la sesión: se genera antes de pintar, porque si la respuesta ya empezó a
        // enviarse (página de más de un búfer) no se puede crear la sesión y el formulario falla.
        Object csrf = request.getAttribute(org.springframework.security.web.csrf.CsrfToken.class.getName());
        if (csrf instanceof org.springframework.security.web.csrf.CsrfToken token) token.getToken();
        io.blocktics.platform.api.LoginBrandingProvider provider = branding.getIfAvailable();
        if (provider != null) {
            try {
                provider.forHost(request.getServerName()).ifPresent(b -> model.addAttribute("brand", b));
            } catch (RuntimeException ignored) {
                // sin marca: login de BlockTics
            }
        }
        return "auth/login";
    }
}
