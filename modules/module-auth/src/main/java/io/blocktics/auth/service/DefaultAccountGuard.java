package io.blocktics.auth.service;

import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * RULE-USER-004: fuera de desarrollo, desactiva al arrancar las cuentas base que conservan su credencial por defecto.
 *
 * <p>Corre dos veces: antes de que el servidor abra el puerto, para que esas credenciales no sirvan ni un momento, y
 * con {@code @Order(30)}, después del initializer headless (20), por si este asignó una contraseña publicada. No toca
 * las cuentas a las que ya se les cambió la contraseña.</p>
 *
 * <p>Si desactivar una cuenta con contraseña publicada dejara la plataforma o su instancia sin quien la administre, se
 * conserva esa sola cuenta, se registra un error en cada arranque y {@link DefaultAccountPolicy} le exige cambiar la
 * contraseña al entrar.</p>
 */
@Service
@Order(30)
public class DefaultAccountGuard implements SmartInitializingSingleton, CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DefaultAccountGuard.class);
    private static final String SUPER_ADMIN = "SUPER_ADMIN";
    private static final Set<String> ADMIN_ROLES = Set.of(SUPER_ADMIN, "ADMIN");

    private final UserRepository userRepository;
    private final DefaultAccountPolicy policy;
    private final SecurityAuditService auditService;

    public DefaultAccountGuard(UserRepository userRepository, DefaultAccountPolicy policy,
                               SecurityAuditService auditService) {
        this.userRepository = userRepository;
        this.policy = policy;
        this.auditService = auditService;
    }

    @Override
    @Transactional
    public void afterSingletonsInstantiated() {
        deactivateDefaultAccounts();
    }

    @Override
    @Transactional
    public void run(String... args) {
        deactivateDefaultAccounts();
    }

    private void deactivateDefaultAccounts() {
        if (!policy.isEnabled()) {
            log.debug("Las cuentas por defecto no se revisan en este entorno");
            return;
        }
        // Los SUPER_ADMIN primero: si hay que conservar una cuenta, es la de mayor alcance
        List<User> defaults = userRepository.findByUsernameIn(DefaultCredentials.USERNAMES).stream()
            .filter(user -> user.getStatus() == User.UserStatus.ACTIVE)
            .filter(policy::usesInitialCredential)
            .sorted(Comparator.comparing((User user) -> !hasRole(user, SUPER_ADMIN)).thenComparing(User::getUsername))
            .toList();
        if (defaults.isEmpty()) {
            return;
        }

        List<User> remainingAdmins = new ArrayList<>(userRepository.findActiveByRoleNames(ADMIN_ROLES).stream()
            .filter(admin -> defaults.stream().noneMatch(user -> Objects.equals(user.getId(), admin.getId())))
            .toList());

        for (User user : defaults) {
            if (!DefaultCredentials.hasPlaceholder(user) && isNeeded(user, remainingAdmins)) {
                remainingAdmins.add(user);
                log.error("SEGURIDAD: la cuenta '{}' usa una contraseña publicada en el repositorio y nadie más puede "
                    + "administrar en su lugar. Sigue activa, pero deberá cambiar la contraseña al entrar.",
                    user.getUsername());
                continue;
            }
            user.setStatus(User.UserStatus.INACTIVE);
            userRepository.save(user);
            log.warn("Cuenta por defecto '{}' desactivada: conservaba su credencial inicial", user.getUsername());
            auditService.logSecurityEvent(SecurityAuditService.SecurityEvent.DEFAULT_ACCOUNT_DISABLED, user.getId(),
                user.getUsername(), null, null, Map.of("rule", "RULE-USER-004"));
        }
    }

    /** Un ADMIN no reemplaza a un SUPER_ADMIN: no puede reactivarlo ni conceder ese rol. */
    private static boolean isNeeded(User user, List<User> remainingAdmins) {
        if (remainingAdmins.stream().anyMatch(admin -> hasRole(admin, SUPER_ADMIN))) {
            return false;
        }
        if (hasRole(user, SUPER_ADMIN)) {
            return true;
        }
        return hasRole(user, "ADMIN")
            && remainingAdmins.stream().noneMatch(admin -> Objects.equals(instanceId(admin), instanceId(user)));
    }

    private static boolean hasRole(User user, String name) {
        return user.getRoles().stream().anyMatch(role -> name.equals(role.getName()));
    }

    private static Object instanceId(User user) {
        return user.getInstance() == null ? null : user.getInstance().getId();
    }
}
