package io.blocktics.auth.web;

import io.blocktics.auth.service.MfaService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.UUID;

/**
 * Segundo paso del login del panel admin: verificación TOTP o código de respaldo (RULE-AUTH-003/004).
 */
@Controller
@RequestMapping("/login/mfa")
public class MfaLoginController {

    private static final Logger log = LoggerFactory.getLogger(MfaLoginController.class);
    private static final String FAILED_ATTR = "BLOCKTICS_MFA_LOGIN_FAILURES";
    private static final int MAX_FAILURES_PER_SESSION = 5;

    private final MfaService mfaService;
    private final LoginBrand loginBrand;

    public MfaLoginController(MfaService mfaService, LoginBrand loginBrand) {
        this.mfaService = mfaService;
        this.loginBrand = loginBrand;
    }

    @GetMapping
    public String form(HttpServletRequest request, HttpSession session, Model model) {
        LoginStage stage = LoginStage.of(session);
        if (stage == null || !stage.mfaPending()) {
            return "redirect:/login";
        }
        loginBrand.addTo(model, request.getServerName());
        return "auth/mfa-login";
    }

    @PostMapping
    public String verify(@RequestParam String code, HttpServletRequest request, HttpSession session, Model model) {
        LoginStage stage = LoginStage.of(session);
        if (stage == null || !stage.mfaPending()) {
            return "redirect:/login";
        }
        UUID userId = stage.userId();
        String normalized = code == null ? "" : code.replaceAll("\\s", "");
        String ip = request.getRemoteAddr();
        String userAgent = request.getHeader("User-Agent");

        if (!normalized.isEmpty() && mfaService.verifyMfaCode(userId, normalized, null, ip, userAgent)) {
            // Se completa la cuenta cuyo código se comprobó, aunque otra petición haya cambiado la sesión
            stage.mfaDone().saveIn(session);
            session.removeAttribute(FAILED_ATTR);
            request.changeSessionId(); // evita fijación de sesión al elevar privilegios
            return "redirect:" + AdminFormLoginHandler.DEFAULT_TARGET;
        }

        int failures = (session.getAttribute(FAILED_ATTR) instanceof Integer n ? n : 0) + 1;
        if (failures >= MAX_FAILURES_PER_SESSION) {
            log.warn("Demasiados códigos MFA inválidos para usuario {} — sesión invalidada", userId);
            SecurityContextHolder.clearContext();
            session.invalidate();
            return "redirect:/login?error";
        }
        session.setAttribute(FAILED_ATTR, failures);
        model.addAttribute("errorMessage", "Código incorrecto. Intenta de nuevo.");
        loginBrand.addTo(model, request.getServerName());
        return "auth/mfa-login";
    }
}
