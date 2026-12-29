package io.blocktics.users.web;

import io.blocktics.auth.service.SessionManagementService;
import io.blocktics.auth.service.UserAccessLoader;
import io.blocktics.platform.event.AccessChangedEvent;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.passkey.PasskeyLoginConfigurer;
import io.blocktics.auth.passkey.PasskeyService;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.service.DefaultCredentials;
import io.blocktics.auth.service.PasswordPolicyService;
import io.blocktics.auth.service.PasswordConfirmation;
import io.blocktics.auth.web.LoginStage;
import io.blocktics.users.dto.UserDto;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Optional;

@Controller
@RequestMapping("/admin/profile")
@PreAuthorize("isAuthenticated()")
public class ProfileController {

    private static final Logger log = LoggerFactory.getLogger(ProfileController.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicyService passwordPolicyService;
    private final PasskeyService passkeyService;
    private final PasswordConfirmation passwordConfirmation;
    private final UserAccessLoader userAccessLoader;
    private final SessionManagementService sessionManagementService;
    private final ApplicationEventPublisher events;
    private final SecurityContextRepository contextRepository = new HttpSessionSecurityContextRepository();

    public ProfileController(UserRepository userRepository, PasswordEncoder passwordEncoder,
                             PasswordPolicyService passwordPolicyService, PasskeyService passkeyService,
                             PasswordConfirmation passwordConfirmation, UserAccessLoader userAccessLoader,
                             SessionManagementService sessionManagementService, ApplicationEventPublisher events) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.passwordPolicyService = passwordPolicyService;
        this.passkeyService = passkeyService;
        this.passwordConfirmation = passwordConfirmation;
        this.userAccessLoader = userAccessLoader;
        this.sessionManagementService = sessionManagementService;
        this.events = events;
    }

    @GetMapping
    public String profile(Authentication auth, Model model, HttpSession session, HttpServletRequest request) {
        LoginStage stage = LoginStage.of(session);
        model.addAttribute("passwordChangeRequired", stage != null && stage.passwordChangeRequired());
        findCurrent(auth)
            .map(UserDto::from)
            .ifPresent(u -> model.addAttribute("user", u));
        if (passkeyService.isEnabled() && auth.getPrincipal() instanceof User current) {
            model.addAttribute("passkeys", passkeyService.list(current));
            model.addAttribute("passkeysAvailable", passkeyService.isAvailableAt(request.getServerName()));
            model.addAttribute("passkeyRecentlyUsed", PasskeyLoginConfigurer.isRecent(session, current));
        }
        return "users/profile";
    }

    @PostMapping("/change-password")
    public String changePassword(Authentication auth,
                                  @RequestParam String currentPassword,
                                  @RequestParam String newPassword,
                                  @RequestParam String confirmPassword,
                                  HttpSession session,
                                  HttpServletRequest request,
                                  HttpServletResponse response,
                                  RedirectAttributes redirectAttrs) {
        if (!newPassword.equals(confirmPassword)) {
            redirectAttrs.addFlashAttribute("errorMessage", "Las contraseñas nuevas no coinciden.");
            return "redirect:/admin/profile";
        }
        if (DefaultCredentials.isPublished(newPassword)) {
            redirectAttrs.addFlashAttribute("errorMessage", "Esa contraseña es pública. Elige una distinta.");
            return "redirect:/admin/profile";
        }
        try {
            passwordPolicyService.validatePassword(newPassword);
        } catch (PasswordPolicyService.PasswordValidationException e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/profile";
        }

        try {
            User user = findCurrent(auth)
                .orElseThrow(() -> new IllegalStateException("Usuario no encontrado"));

            PasswordConfirmation.Result confirmation = passwordConfirmation.confirm(user, currentPassword,
                request.getRemoteAddr(), request.getHeader("User-Agent"));
            if (confirmation != PasswordConfirmation.Result.CONFIRMED) {
                redirectAttrs.addFlashAttribute("errorMessage", confirmation == PasswordConfirmation.Result.BLOCKED
                    ? "Demasiados intentos. Espera 15 minutos." : "La contraseña actual no es correcta.");
                return "redirect:/admin/profile";
            }

            user.setPasswordHash(passwordEncoder.encode(newPassword));
            User saved = userRepository.save(user);
            keepOnlyThisSession(saved, auth, request, response);
            LoginStage stage = LoginStage.of(session);
            if (stage != null) stage.passwordChanged().saveIn(session);
            log.info("Contraseña cambiada para usuario: {}", user.getUsername());
            redirectAttrs.addFlashAttribute("successMessage", "Contraseña actualizada. Se cerraron tus demás sesiones."
                + (passkeyService.isEnabled() && !passkeyService.list(user).isEmpty()
                    ? " Tus passkeys siguen sirviendo para entrar: quita abajo las que no reconozcas." : "")
                + " Si tienes tokens de API, siguen activos.");
        } catch (Exception e) {
            log.error("Error cambiando contraseña: {}", e.getMessage());
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/profile";
    }

    @PostMapping("/update")
    public String updateProfile(Authentication auth,
                                 @RequestParam(required = false) String firstName,
                                 @RequestParam(required = false) String lastName,
                                 @RequestParam(required = false) String locale,
                                 @RequestParam(required = false) String timezone,
                                 RedirectAttributes redirectAttrs) {
        try {
            User user = findCurrent(auth)
                .orElseThrow(() -> new IllegalStateException("Usuario no encontrado"));

            if (firstName != null) user.setFirstName(firstName);
            if (lastName  != null) user.setLastName(lastName);
            if (locale    != null) user.setLocale(locale);
            if (timezone  != null) user.setTimezone(timezone);

            userRepository.save(user);
            redirectAttrs.addFlashAttribute("successMessage", "Perfil actualizado correctamente.");
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/profile";
    }

    /** RULE-SESSION-005: esta sesión pasa a la contraseña nueva; las demás se cierran en su siguiente petición. */
    private void keepOnlyThisSession(User user, Authentication auth, HttpServletRequest request, HttpServletResponse response) {
        User current = userAccessLoader.load(user);
        var updated = UsernamePasswordAuthenticationToken.authenticated(current, null, current.getAuthorities());
        updated.setDetails(auth.getDetails());
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(updated);
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, request, response);
        sessionManagementService.terminateAllUserSessions(user.getId(), "PASSWORD_CHANGED", user.getId().toString());
        events.publishEvent(new AccessChangedEvent(user.getInstance() != null ? user.getInstance().getId() : null, user.getId()));
    }

    /** Por id: el nombre de usuario solo es único por instancia (RULE-USER-001). */
    private Optional<User> findCurrent(Authentication auth) {
        if (auth.getPrincipal() instanceof User current && current.getId() != null) {
            return userRepository.findById(current.getId());
        }
        return userRepository.findByUsername(auth.getName()).or(() -> userRepository.findByEmail(auth.getName()));
    }
}
