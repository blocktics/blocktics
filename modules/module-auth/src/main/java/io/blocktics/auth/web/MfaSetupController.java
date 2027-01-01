package io.blocktics.auth.web;

import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.service.MfaService;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.UUID;

@Controller
@RequestMapping("/admin/mfa")
@PreAuthorize("isAuthenticated()")
public class MfaSetupController {

    private static final Logger log = LoggerFactory.getLogger(MfaSetupController.class);

    private final MfaService mfaService;
    private final UserRepository userRepository;

    public MfaSetupController(MfaService mfaService, UserRepository userRepository) {
        this.mfaService = mfaService;
        this.userRepository = userRepository;
    }

    @GetMapping
    public String setupPage(Authentication auth, Model model) {
        User user = resolveUser(auth);
        if (user == null) return "redirect:/admin/profile";

        mfaService.getMfaInfo(user.getId()).ifPresentOrElse(
            info -> {
                model.addAttribute("mfaEnabled", info.enabled());
                model.addAttribute("mfaInfo", info);
            },
            () -> model.addAttribute("mfaEnabled", false)
        );

        model.addAttribute("pageTitle", "Configurar MFA");
        return "auth/mfa-setup";
    }

    @PostMapping("/setup")
    public String initiateSetup(Authentication auth, Model model) {
        User user = resolveUser(auth);
        if (user == null) return "redirect:/admin/profile";

        MfaService.MfaSetupResponse setup = mfaService.setupMfa(user.getId(), user.getUsername());
        model.addAttribute("secretKey", setup.secretKey());
        model.addAttribute("qrCodeUrl", setup.qrCodeUrl());
        model.addAttribute("backupCodes", setup.backupCodes());
        model.addAttribute("accountIssuer", setup.issuer());
        model.addAttribute("accountName", setup.account());
        model.addAttribute("userId", user.getId());
        model.addAttribute("pageTitle", "Configurar MFA — Paso 2");
        return "auth/mfa-setup-scan";
    }

    @PostMapping("/verify")
    public String verifyAndEnable(@RequestParam String code,
                                   Authentication auth,
                                   RedirectAttributes ra) {
        User user = resolveUser(auth);
        if (user == null) return "redirect:/admin/profile";

        boolean ok = mfaService.verifyAndEnableMfa(user.getId(), code);
        if (ok) {
            ra.addFlashAttribute("successMessage", "MFA habilitado correctamente. Guarda tus códigos de respaldo en un lugar seguro.");
            log.info("MFA habilitado para usuario: {}", user.getUsername());
        } else {
            ra.addFlashAttribute("errorMessage", "Código incorrecto. Intenta de nuevo.");
        }
        return "redirect:/admin/mfa";
    }

    @PostMapping("/disable")
    public String disable(@RequestParam(required = false) String code,
                          Authentication auth,
                          HttpServletRequest request,
                          RedirectAttributes ra) {
        User user = resolveUser(auth);
        if (user == null) return "redirect:/admin/profile";

        // Re-autenticación: desactivar MFA exige un código TOTP o de respaldo válido
        if (!confirmWithCode(user, code, request)) {
            ra.addFlashAttribute("errorMessage", "Código incorrecto. MFA sigue activo.");
            return "redirect:/admin/mfa";
        }

        mfaService.disableMfa(user.getId(), "Deshabilitado por el usuario desde el panel admin");
        ra.addFlashAttribute("successMessage", "MFA deshabilitado.");
        return "redirect:/admin/mfa";
    }

    @PostMapping("/regenerate-codes")
    public String regenerateCodes(@RequestParam(required = false) String code,
                                  Authentication auth,
                                  HttpServletRequest request,
                                  Model model,
                                  RedirectAttributes ra) {
        User user = resolveUser(auth);
        if (user == null) return "redirect:/admin/profile";

        if (!confirmWithCode(user, code, request)) {
            ra.addFlashAttribute("errorMessage", "Código incorrecto. No se regeneraron los códigos de respaldo.");
            return "redirect:/admin/mfa";
        }

        String[] codes = mfaService.regenerateBackupCodes(user.getId());
        model.addAttribute("backupCodes", codes);
        model.addAttribute("regenerated", true);
        model.addAttribute("mfaEnabled", true);
        model.addAttribute("pageTitle", "Códigos de respaldo MFA");
        return "auth/mfa-setup";
    }

    private boolean confirmWithCode(User user, String code, HttpServletRequest request) {
        String normalized = code == null ? "" : code.replaceAll("\\s", "");
        return !normalized.isEmpty() && mfaService.verifyMfaCode(
            user.getId(), normalized, null, request.getRemoteAddr(), request.getHeader("User-Agent"));
    }

    private User resolveUser(Authentication auth) {
        if (auth == null) return null;
        if (auth.getPrincipal() instanceof User user) return user;
        return userRepository.findByUsername(auth.getName())
            .or(() -> userRepository.findByEmail(auth.getName()))
            .orElse(null);
    }
}
