package io.blocktics.auth.passkey;

import io.blocktics.auth.domain.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.webauthn.api.AuthenticatorAttestationResponse;
import org.springframework.security.web.webauthn.api.PublicKeyCredential;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialCreationOptions;
import org.springframework.security.web.webauthn.jackson.WebauthnJacksonModule;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Alta y baja de las passkeys propias, desde el perfil. Cuelga de {@code /admin/profile} para heredar los filtros del
 * panel: sin MFA ni cambio de contraseña pendientes, y con CSRF.
 */
@Controller
@RequestMapping("/admin/profile/passkeys")
@PreAuthorize("isAuthenticated()")
public class PasskeyController {

    private static final String PENDING_ATTR = "BLOCKTICS_PASSKEY_REGISTRATION";
    private static final Duration PENDING_TTL = Duration.ofMinutes(5);
    private static final int MAX_LABEL = 60;

    private final PasskeyService service;
    private final JsonMapper mapper = JsonMapper.builder().addModule(new WebauthnJacksonModule()).build();

    public PasskeyController(PasskeyService service) {
        this.service = service;
    }

    record StartRequest(String label, String password) {
        /** Spring puede escribir el cuerpo en el log con nivel DEBUG. */
        @Override
        public String toString() {
            return "StartRequest[label=" + label + "]";
        }
    }

    private record Pending(UUID userId, PublicKeyCredentialCreationOptions options, String label, Instant at)
        implements Serializable {}

    @PostMapping(path = "/options", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> start(Authentication authentication, @RequestBody StartRequest body,
                                        HttpServletRequest request, HttpSession session) {
        String label = body.label() == null ? "" : body.label().strip();
        if (label.isEmpty() || label.length() > MAX_LABEL) {
            throw new PasskeyService.PasskeyException("Escribe un nombre de hasta " + MAX_LABEL + " caracteres.");
        }
        User user = currentUser(authentication);
        PublicKeyCredentialCreationOptions options = service.startRegistration(authentication, body.password(),
            PasskeyLoginConfigurer.isRecent(session, user), request.getRemoteAddr(), request.getHeader("User-Agent"));
        session.setAttribute(PENDING_ATTR, new Pending(user.getId(), options, label, Instant.now()));
        return ResponseEntity.ok(mapper.writeValueAsString(options));
    }

    @PostMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> finish(Authentication authentication, @RequestBody String body,
                                         HttpServletRequest request, HttpSession session) {
        Object stored = session.getAttribute(PENDING_ATTR);
        session.removeAttribute(PENDING_ATTR);   // un solo uso, salga bien o mal
        if (!(stored instanceof Pending pending) || !pending.userId().equals(currentUser(authentication).getId())
                || pending.at().isBefore(Instant.now().minus(PENDING_TTL))) {
            throw new PasskeyService.PasskeyException("La solicitud caducó. Inténtalo de nuevo.");
        }
        PublicKeyCredential<AuthenticatorAttestationResponse> credential;
        try {
            credential = mapper.readValue(body, new TypeReference<>() {});
        } catch (JacksonException | IllegalArgumentException e) {
            throw new PasskeyService.PasskeyException("No se pudo leer la respuesta del dispositivo.");
        }
        service.finishRegistration(authentication, pending.options(), credential, pending.label(),
            request.getRemoteAddr(), request.getHeader("User-Agent"));
        return ResponseEntity.ok("{\"success\":true}");
    }

    @PostMapping("/{id}/delete")
    public String remove(Authentication authentication, @PathVariable UUID id, HttpServletRequest request,
                         RedirectAttributes redirectAttrs) {
        boolean removed = service.remove(currentUser(authentication), id,
            request.getRemoteAddr(), request.getHeader("User-Agent"));
        if (removed) redirectAttrs.addFlashAttribute("successMessage", "Passkey quitada.");
        else redirectAttrs.addFlashAttribute("errorMessage", "Esa passkey ya no existe.");
        return "redirect:/admin/profile";
    }

    @ExceptionHandler(PasskeyService.PasskeyException.class)
    ResponseEntity<Map<String, String>> rejected(PasskeyService.PasskeyException e) {
        return ResponseEntity.badRequest().contentType(MediaType.APPLICATION_JSON).body(Map.of("message", e.getMessage()));
    }

    private static User currentUser(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof User user) return user;
        throw new PasskeyService.PasskeyException("Las passkeys no están disponibles.");
    }
}
