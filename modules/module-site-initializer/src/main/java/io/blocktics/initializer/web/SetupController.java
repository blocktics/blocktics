package io.blocktics.initializer.web;

import io.blocktics.auth.service.DefaultCredentials;
import io.blocktics.auth.service.PasswordPolicyService;
import io.blocktics.auth.service.SecurityAuditService;
import io.blocktics.initializer.domain.SetupForm;
import io.blocktics.initializer.service.SetupService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Map;
import java.util.UUID;

/**
 * Wizard de primer arranque: 3 pasos + confirmación.
 * El estado del formulario se acumula en sesión HTTP entre pasos.
 */
@Controller
@RequestMapping("/setup")
public class SetupController {

    private static final Logger log = LoggerFactory.getLogger(SetupController.class);
    private static final String SESSION_FORM = "setup_form";
    private static final String SESSION_UNLOCKED = "setup_unlocked";

    private final SetupService setupService;
    private final SetupWizardAccess wizardAccess;
    private final PasswordPolicyService passwordPolicyService;
    private final PasswordEncoder passwordEncoder;
    private final SecurityAuditService auditService;

    public SetupController(SetupService setupService,
                           SetupWizardAccess wizardAccess,
                           PasswordPolicyService passwordPolicyService,
                           PasswordEncoder passwordEncoder,
                           SecurityAuditService auditService) {
        this.setupService = setupService;
        this.wizardAccess = wizardAccess;
        this.passwordPolicyService = passwordPolicyService;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
    }

    // ── Código de instalación ────────────────────────────────────────────────

    @PostMapping("/unlock")
    public String unlock(@RequestParam(name = "code", required = false) String code,
                         HttpServletRequest request, Model model) {
        if (!wizardAccess.isAvailable()) {
            return "redirect:/admin";
        }
        SetupWizardAccess.Unlock result =
            wizardAccess.unlock(code, request.getRemoteAddr(), request.getHeader("User-Agent"));
        if (result != SetupWizardAccess.Unlock.ACCEPTED) {
            model.addAttribute(result == SetupWizardAccess.Unlock.WRONG_CODE ? "invalidCode" : "tooManyAttempts", true);
            return "setup/unlock";
        }
        // Id nuevo: una cookie plantada antes de escribir el código no debe quedar desbloqueada
        HttpSession session = request.getSession();
        request.changeSessionId();
        session.setAttribute(SESSION_UNLOCKED, Boolean.TRUE);
        return "redirect:/setup";
    }

    // ── Paso 1: Info del sitio ───────────────────────────────────────────────

    @GetMapping
    public String step1(Model model, HttpSession session) {
        if (!wizardAccess.isAvailable()) {
            return "redirect:/admin";
        }
        if (!isUnlocked(session)) {
            return "setup/unlock";
        }
        SetupForm form = getOrCreateForm(session);
        model.addAttribute("form", form);
        model.addAttribute("step", 1);
        return "setup/step1";
    }

    @PostMapping("/step1")
    public String saveStep1(@Valid @ModelAttribute("form") SetupForm form,
                            BindingResult result,
                            HttpSession session,
                            Model model) {
        if (isBlocked(session)) {
            return "redirect:/setup";
        }
        if (result.hasFieldErrors("siteName") || result.hasFieldErrors("organizationName")
                || result.hasFieldErrors("domain") || result.hasFieldErrors("description")) {
            model.addAttribute("step", 1);
            return "setup/step1";
        }
        SetupForm existing = getOrCreateForm(session);
        existing.setSiteName(form.getSiteName());
        existing.setOrganizationName(form.getOrganizationName());
        existing.setDomain(form.getDomain());
        existing.setDescription(form.getDescription());
        existing.setLocale(form.getLocale() != null ? form.getLocale() : "es-CO");
        existing.setTimezone(form.getTimezone() != null ? form.getTimezone() : "America/Bogota");
        session.setAttribute(SESSION_FORM, existing);
        return "redirect:/setup/step2";
    }

    // ── Paso 2: Cuenta administrador ────────────────────────────────────────

    @GetMapping("/step2")
    public String step2(Model model, HttpSession session) {
        if (isBlocked(session)) {
            return "redirect:/setup";
        }
        SetupForm form = getOrCreateForm(session);
        model.addAttribute("form", form);
        model.addAttribute("step", 2);
        return "setup/step2";
    }

    @PostMapping("/step2")
    public String saveStep2(@Valid @ModelAttribute("form") SetupForm form,
                            BindingResult result,
                            HttpSession session,
                            Model model) {
        if (isBlocked(session)) {
            return "redirect:/setup";
        }
        boolean hasErrors = result.hasFieldErrors("adminUsername")
                || result.hasFieldErrors("adminEmail")
                || result.hasFieldErrors("adminPassword");

        if (!form.passwordsMatch()) {
            result.rejectValue("adminPasswordConfirm", "mismatch", "Las contraseñas no coinciden");
            hasErrors = true;
        }

        if (!hasErrors && DefaultCredentials.isPublished(form.getAdminPassword())) {
            result.rejectValue("adminPassword", "published", "Esa contraseña es pública. Elige una distinta");
            hasErrors = true;
        }

        if (!hasErrors) {
            try {
                passwordPolicyService.validatePassword(form.getAdminPassword());
            } catch (PasswordPolicyService.PasswordValidationException e) {
                result.rejectValue("adminPassword", "policy", e.getMessage());
                hasErrors = true;
            }
        }

        if (hasErrors) {
            model.addAttribute("step", 2);
            return "setup/step2";
        }

        SetupForm existing = getOrCreateForm(session);
        existing.setAdminUsername(form.getAdminUsername());
        existing.setAdminEmail(form.getAdminEmail());
        existing.useEncodedAdminPassword(passwordEncoder.encode(form.getAdminPassword()));
        session.setAttribute(SESSION_FORM, existing);
        return "redirect:/setup/step3";
    }

    // ── Paso 3: Opciones ────────────────────────────────────────────────────

    @GetMapping("/step3")
    public String step3(Model model, HttpSession session) {
        if (isBlocked(session)) {
            return "redirect:/setup";
        }
        SetupForm form = getOrCreateForm(session);
        model.addAttribute("form", form);
        model.addAttribute("step", 3);
        return "setup/step3";
    }

    @PostMapping("/step3")
    public String saveStep3(@ModelAttribute("form") SetupForm form,
                            HttpSession session) {
        if (isBlocked(session)) {
            return "redirect:/setup";
        }
        SetupForm existing = getOrCreateForm(session);
        existing.setLoadDemoData(form.isLoadDemoData());
        existing.setInstallCms(form.isInstallCms());
        existing.setInstallCatalog(form.isInstallCatalog());
        session.setAttribute(SESSION_FORM, existing);
        return "redirect:/setup/confirm";
    }

    // ── Confirmación y ejecución ─────────────────────────────────────────────

    @GetMapping("/confirm")
    public String confirm(Model model, HttpSession session) {
        if (isBlocked(session)) {
            return "redirect:/setup";
        }
        SetupForm form = getOrCreateForm(session);
        model.addAttribute("form", form);
        model.addAttribute("step", 4);
        return "setup/confirm";
    }

    @PostMapping("/confirm")
    public String executeSetup(HttpServletRequest request, HttpSession session, RedirectAttributes redirectAttrs) {
        if (isBlocked(session)) {
            return "redirect:/setup";
        }
        SetupForm form = getOrCreateForm(session);
        if (form.getSiteName() == null) {
            return "redirect:/setup";
        }
        if (form.getEncodedAdminPassword() == null) {
            return "redirect:/setup/step2";
        }
        try {
            UUID instanceId = setupService.executeWizardSetup(form);
            auditService.logSecurityEvent(SecurityAuditService.SecurityEvent.SETUP_COMPLETED, form.getAdminUsername(),
                request.getRemoteAddr(), request.getHeader("User-Agent"), Map.of("role", "SUPER_ADMIN"));
            session.removeAttribute(SESSION_FORM);
            session.removeAttribute(SESSION_UNLOCKED);
            redirectAttrs.addFlashAttribute("instanceId", instanceId);
            redirectAttrs.addFlashAttribute("adminUsername", form.getAdminUsername());
            return "redirect:/setup/done";
        } catch (Exception e) {
            log.error("No se pudo completar el setup inicial", e);
            redirectAttrs.addFlashAttribute("error",
                "No se pudo crear el sitio y no se guardó ningún cambio. Revisa el log del servidor y vuelve a intentarlo.");
            return "redirect:/setup/confirm";
        }
    }

    @GetMapping("/done")
    public String done(Model model) {
        model.addAttribute("step", 5);
        return "setup/done";
    }

    // ── Helper ──────────────────────────────────────────────────────────────

    private static boolean isUnlocked(HttpSession session) {
        return Boolean.TRUE.equals(session.getAttribute(SESSION_UNLOCKED));
    }

    /** /setup decide a dónde ir: al panel si el asistente está cerrado, o a pedir el código. */
    private boolean isBlocked(HttpSession session) {
        return !isUnlocked(session) || !wizardAccess.isAvailable();
    }

    private SetupForm getOrCreateForm(HttpSession session) {
        SetupForm form = (SetupForm) session.getAttribute(SESSION_FORM);
        if (form == null) {
            form = new SetupForm();
            session.setAttribute(SESSION_FORM, form);
        }
        return form;
    }
}
