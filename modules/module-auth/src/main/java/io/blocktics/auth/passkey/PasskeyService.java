package io.blocktics.auth.passkey;

import com.webauthn4j.verifier.exception.MaliciousCounterValueException;
import io.blocktics.auth.service.PasswordConfirmation;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.service.SecurityAuditService;
import io.blocktics.auth.service.UserAccessLoader;
import io.blocktics.platform.notifications.NotificationAPI;
import io.blocktics.platform.notifications.NotificationRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.webauthn.api.AuthenticatorAttestationResponse;
import org.springframework.security.web.webauthn.api.AuthenticatorSelectionCriteria;
import org.springframework.security.web.webauthn.api.PublicKeyCredential;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialCreationOptions;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRpEntity;
import org.springframework.security.web.webauthn.api.ResidentKeyRequirement;
import org.springframework.security.web.webauthn.api.UserVerificationRequirement;
import org.springframework.security.web.webauthn.management.ImmutablePublicKeyCredentialCreationOptionsRequest;
import org.springframework.security.web.webauthn.management.ImmutableRelyingPartyRegistrationRequest;
import org.springframework.security.web.webauthn.management.RelyingPartyAuthenticationRequest;
import org.springframework.security.web.webauthn.management.RelyingPartyPublicKey;
import org.springframework.security.web.webauthn.management.WebAuthnRelyingPartyOperations;
import org.springframework.security.web.webauthn.management.Webauthn4JRelyingPartyOperations;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Entrada, alta y baja de passkeys (ADR-0062, RULE-AUTH-009). */
@Service
public class PasskeyService {

    static final int MAX_PER_USER = 10;
    private static final Logger log = LoggerFactory.getLogger(PasskeyService.class);

    private final PasskeySettings settings;
    private final UserPasskeyRepository repository;
    private final UserRepository userRepository;
    private final UserAccessLoader userAccessLoader;
    private final PasswordConfirmation passwordConfirmation;
    private final TransactionTemplate transaction;
    private final SecurityAuditService auditService;
    private final ObjectProvider<NotificationAPI> notifications;
    private final WebAuthnRelyingPartyOperations operations;

    public PasskeyService(PasskeySettings settings, UserPasskeyRepository repository, UserRepository userRepository,
                          UserAccessLoader userAccessLoader, PasswordConfirmation passwordConfirmation,
                          PlatformTransactionManager transactionManager, SecurityAuditService auditService,
                          ObjectProvider<NotificationAPI> notifications) {
        this.settings = settings;
        this.repository = repository;
        this.userRepository = userRepository;
        this.userAccessLoader = userAccessLoader;
        this.passwordConfirmation = passwordConfirmation;
        this.transaction = new TransactionTemplate(transactionManager);
        this.auditService = auditService;
        this.notifications = notifications;
        this.operations = settings.isEnabled() ? operations(settings, repository) : null;
    }

    /** La verificación del usuario (PIN o biometría) es obligatoria: por eso la passkey cuenta como dos factores. */
    private static WebAuthnRelyingPartyOperations operations(PasskeySettings settings, UserPasskeyRepository repository) {
        var operations = new Webauthn4JRelyingPartyOperations(new PasskeyStore.Identities(), new PasskeyStore(repository),
            PublicKeyCredentialRpEntity.builder().id(settings.rpId()).name("BlockTics").build(), settings.origins());
        operations.setCustomizeCreationOptions(options -> options.authenticatorSelection(
            AuthenticatorSelectionCriteria.builder()
                .userVerification(UserVerificationRequirement.REQUIRED)
                .residentKey(ResidentKeyRequirement.REQUIRED)
                .build()));
        operations.setCustomizeRequestOptions(options -> options.userVerification(UserVerificationRequirement.REQUIRED));
        return operations;
    }

    public boolean isEnabled() {
        return settings.isEnabled();
    }

    public boolean isAvailableAt(String host) {
        return settings.isAvailableAt(host);
    }

    public WebAuthnRelyingPartyOperations operations() {
        return operations;
    }

    /** Comprueba la firma y devuelve la misma autenticación que el login con contraseña, con nuestro {@link User}. */
    @Transactional
    public Authentication authenticate(RelyingPartyAuthenticationRequest request) {
        UserPasskey passkey = repository.findByCredentialId(request.getPublicKey().getRawId().toBase64UrlString())
            .orElseThrow(() -> new LoginRejected(LoginRejected.Reason.UNKNOWN_CREDENTIAL, null, null));
        UUID userId = passkey.getUserId();
        try {
            if (!userId.equals(PasskeyStore.userIdOf(operations.authenticate(request).getId()))) {
                throw new IllegalStateException("La credencial y la cuenta no coinciden");
            }
        } catch (MaliciousCounterValueException e) {
            throw new LoginRejected(LoginRejected.Reason.COUNTER_WENT_BACK, userId, e);
        } catch (RuntimeException e) {
            throw new LoginRejected(LoginRejected.Reason.INVALID_ASSERTION, userId, e);
        }
        User user = userRepository.findByIdAndInstanceId(userId, passkey.getInstanceId())
            .filter(found -> found.getStatus() == User.UserStatus.ACTIVE)   // RULE-USER-002
            .map(userAccessLoader::load)
            .orElseThrow(() -> new LoginRejected(LoginRejected.Reason.ACCOUNT_NOT_ACTIVE, userId, null));
        return UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities());
    }

    /** Paso 1 del alta. La contraseña no hace falta si acaba de entrar con otra passkey. */
    public PublicKeyCredentialCreationOptions startRegistration(Authentication authentication, String password,
                                                                boolean recentPasskey, String ip, String userAgent) {
        User user = activeOwner(authentication);
        if (!recentPasskey) {
            switch (passwordConfirmation.confirm(user, password, ip, userAgent)) {
                case BLOCKED -> throw new PasskeyException("Demasiados intentos. Espera 15 minutos.");
                case WRONG -> throw new PasskeyException("La contraseña no es correcta.");
                case CONFIRMED -> { }
            }
        }
        requireRoom(user);
        return operations.createPublicKeyCredentialCreationOptions(
            new ImmutablePublicKeyCredentialCreationOptionsRequest(authentication));
    }

    /** Paso 2: guarda la clave pública. El aviso sale después de confirmar la transacción. */
    public void finishRegistration(Authentication authentication, PublicKeyCredentialCreationOptions options,
                                   PublicKeyCredential<AuthenticatorAttestationResponse> credential, String label,
                                   String ip, String userAgent) {
        User user = activeOwner(authentication);
        try {
            transaction.executeWithoutResult(status -> {
                userRepository.lockById(user.getId());   // dos altas a la vez no superan el máximo
                requireRoom(user);
                operations.registerCredential(new ImmutableRelyingPartyRegistrationRequest(options,
                    new RelyingPartyPublicKey(credential, label)));
            });
        } catch (PasskeyException e) {
            throw e;
        } catch (RuntimeException e) {
            log.info("Alta de passkey rechazada para {}: {}", user.getId(), e.getClass().getSimpleName());
            throw new PasskeyException("No se pudo comprobar la passkey. Inténtalo de nuevo.");
        }
        audit(SecurityAuditService.SecurityEvent.PASSKEY_ADDED, user, ip, userAgent, "PASSKEY_ADDED");
        tell(user, "Passkey añadida a tu cuenta", "Se añadió la passkey «" + label
            + "». Si no fuiste tú, quítala desde tu perfil y cambia la contraseña.");
    }

    public boolean remove(User user, UUID passkeyId, String ip, String userAgent) {
        return remove(user, passkeyId, ip, userAgent, Map.of("reason", "PASSKEY_REMOVED"),
            "». Si no fuiste tú, cambia la contraseña.");
    }

    /** Quien llama comprueba que el administrador puede gestionar esa cuenta. */
    public boolean removeAsAdmin(User user, UUID passkeyId, UUID adminId, String ip, String userAgent) {
        return remove(user, passkeyId, ip, userAgent, Map.of("reason", "REMOVED_BY_ADMIN", "removed_by", String.valueOf(adminId)),
            "». La quitó un administrador.");
    }

    private boolean remove(User user, UUID passkeyId, String ip, String userAgent, Map<String, Object> details, String notice) {
        if (user.getInstance() == null) return false;
        return repository.findByIdAndInstanceIdAndUserId(passkeyId, user.getInstance().getId(), user.getId())
            .map(passkey -> {
                repository.delete(passkey);
                auditService.logSecurityEvent(SecurityAuditService.SecurityEvent.PASSKEY_REMOVED, user.getId(), ip, userAgent, details);
                tell(user, "Passkey quitada de tu cuenta", "Se quitó la passkey «" + passkey.getLabel()
                    + notice);
                return true;
            }).orElse(false);
    }

    /**
     * Quita todas las de una cuenta. Se usa cuando un administrador le cambia la contraseña o la reactiva: quien hubiera
     * registrado una passkey antes no debe conservar el acceso.
     */
    @Transactional
    public void revokeAll(User user, String reason) {
        long removed = repository.deleteByUserId(user.getId());
        if (removed > 0) {
            auditService.logSecurityEvent(SecurityAuditService.SecurityEvent.PASSKEY_REMOVED, user.getId(), null, null,
                Map.of("reason", reason, "count", removed));
        }
    }

    private void requireRoom(User user) {
        if (repository.countByUserId(user.getId()) >= MAX_PER_USER) {
            throw new PasskeyException("Ya tienes " + MAX_PER_USER + " passkeys. Quita una para añadir otra.");
        }
    }

    @Transactional(readOnly = true)
    public List<View> list(User user) {
        if (user.getInstance() == null) return List.of();
        return repository.findByInstanceIdAndUserIdOrderByCreatedAtDesc(user.getInstance().getId(), user.getId()).stream()
            .map(passkey -> new View(passkey.getId(), passkey.getLabel(), passkey.getCreatedAt(), passkey.getLastUsedAt()))
            .toList();
    }

    /** Relee la cuenta: la copia de la sesión puede tener una contraseña o un estado antiguos. */
    private User activeOwner(Authentication authentication) {
        if (!isEnabled() || authentication == null || !(authentication.getPrincipal() instanceof User sessionUser)) {
            throw new PasskeyException("Las passkeys no están disponibles.");
        }
        return userRepository.findById(sessionUser.getId())
            .filter(user -> user.getStatus() == User.UserStatus.ACTIVE && user.getInstance() != null)
            .orElseThrow(() -> new PasskeyException("Las passkeys no están disponibles para esta cuenta."));
    }

    private void audit(SecurityAuditService.SecurityEvent event, User user, String ip, String userAgent, String reason) {
        auditService.logSecurityEvent(event, user.getId(), ip, userAgent, Map.of("reason", reason));
    }

    /** El módulo de notificaciones es opcional, y un fallo suyo no debe deshacer el cambio. */
    private void tell(User user, String title, String body) {
        try {
            notifications.ifAvailable(api -> api.send(NotificationRequest.inAppAndEmail(user.getInstance().getId(),
                user.getId(), user.getEmail(), "security.passkeys", title, body, "/admin/profile", null, null)));
        } catch (RuntimeException e) {
            log.warn("No se pudo avisar del cambio de passkeys a {}: {}", user.getId(), e.getClass().getSimpleName());
        }
    }

    public record View(UUID id, String label, LocalDateTime createdAt, LocalDateTime lastUsedAt) {}

    /** Entrada rechazada. El motivo es para la auditoría, no para el cliente. */
    static class LoginRejected extends BadCredentialsException {

        enum Reason { UNKNOWN_CREDENTIAL, INVALID_ASSERTION, COUNTER_WENT_BACK, ACCOUNT_NOT_ACTIVE }

        private final Reason reason;
        private final UUID userId;

        LoginRejected(Reason reason, UUID userId, Throwable cause) {
            super("Passkey no válida", cause);
            this.reason = reason;
            this.userId = userId;
        }

        Reason reason() { return reason; }

        UUID userId() { return userId; }
    }

    /** Su mensaje se muestra al usuario. */
    static class PasskeyException extends RuntimeException {
        PasskeyException(String message) {
            super(message);
        }
    }
}
