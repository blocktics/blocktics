package io.blocktics.auth.service;

import io.blocktics.auth.domain.*;
import io.blocktics.auth.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;

@Service
@Order(10)
public class DataInitializationService implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializationService.class);

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final InstanceRepository instanceRepository;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicyService passwordPolicyService;
    private final boolean seedDevData;

    public DataInitializationService(UserRepository userRepository,
                                      RoleRepository roleRepository,
                                      PermissionRepository permissionRepository,
                                      InstanceRepository instanceRepository,
                                      PasswordEncoder passwordEncoder,
                                      PasswordPolicyService passwordPolicyService,
                                      @Value("${blocktics.bootstrap.seed-dev-data:false}") boolean seedDevData) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.permissionRepository = permissionRepository;
        this.instanceRepository = instanceRepository;
        this.passwordEncoder = passwordEncoder;
        this.passwordPolicyService = passwordPolicyService;
        this.seedDevData = seedDevData;
    }

    @Override
    @Transactional
    public void run(String... args) throws Exception {
        log.info("Iniciando bootstrap base de permisos y roles...");
        createDefaultPermissions();
        createDefaultRoles();
        if (seedDevData) {
            log.warn("blocktics.bootstrap.seed-dev-data=true — creando instancia y usuarios de desarrollo");
            Instance defaultInstance = createDefaultInstance();
            createDefaultUsers(defaultInstance);
        } else {
            log.info("Seed de instancia/usuarios dev deshabilitado (delegado a /setup o headless initializer)");
        }
        log.info("Bootstrap base completado");
    }

    private void createDefaultPermissions() {
        if (permissionRepository.count() > 0) {
            log.info("Permisos ya existen, saltando creación");
            return;
        }

        log.info("Creando permisos por defecto...");
        Arrays.stream(Permission.PredefinedPermissions.values()).forEach(perm -> {
            Permission permission = Permission.builder()
                .name(perm.name().toLowerCase().replace("_", ":"))
                .resource(perm.getResource())
                .action(perm.getAction())
                .description(perm.getDescription())
                .build();
            permissionRepository.save(permission);
        });
    }

    private void createDefaultRoles() {
        if (roleRepository.count() > 0) {
            log.info("Roles ya existen, saltando creación");
            return;
        }

        log.info("Creando roles por defecto...");
        List<Permission> allPermissions = permissionRepository.findAll();

        Arrays.stream(Role.PredefinedRoles.values()).forEach(roleEnum -> {
            Role role = Role.builder()
                .name(roleEnum.name())
                .description(roleEnum.getDescription())
                .level(roleEnum.getLevel())
                .scope(roleEnum.getScope())
                .build();
            role.setPermissions(getPermissionsForRole(roleEnum, allPermissions));
            roleRepository.save(role);
        });
    }

    private List<Permission> getPermissionsForRole(Role.PredefinedRoles roleEnum, List<Permission> allPermissions) {
        return allPermissions.stream()
            .filter(perm -> switch (roleEnum) {
                case SUPER_ADMIN -> true;
                case ADMIN -> !perm.getName().contains("system:admin");
                case INSTANCE_MANAGER -> perm.getResource().equals("instance") || perm.getResource().equals("user");
                case USER_MANAGER -> perm.getResource().equals("user");
                case EDITOR, SITE_EDITOR -> perm.getResource().equals("content") &&
                               (perm.getAction().equals("create") || perm.getAction().equals("read") || perm.getAction().equals("update"));
                case SITE_ADMIN -> perm.getResource().equals("content") || perm.getResource().equals("cms");
                case VIEWER -> perm.getAction().equals("read");
                case GUEST, SITE_MEMBER -> perm.getResource().equals("content") && perm.getAction().equals("read");
            })
            .toList();
    }

    private Instance createDefaultInstance() {
        if (instanceRepository.count() > 0) {
            log.info("Instancia ya existe, retornando instancia existente");
            return instanceRepository.findAll().get(0);
        }

        log.info("Creando instancia por defecto...");
        return instanceRepository.save(Instance.createDefaultInstance());
    }

    private void createDefaultUsers(Instance defaultInstance) {
        log.info("Verificando usuarios por defecto...");
        ensureDefaultUser("admin", "admin@blocktics.com", "Administrador", "Sistema",
                          DefaultCredentials.ADMIN_PASSWORD, User.UserStatus.ACTIVE, defaultInstance, List.of("SUPER_ADMIN", "ADMIN"));
        ensureDefaultUser("editor", "editor@blocktics.com", "Editor", "Sistema",
                          DefaultCredentials.EDITOR_PASSWORD, User.UserStatus.ACTIVE, defaultInstance, List.of("EDITOR"));
        ensureDefaultUser("viewer", "viewer@blocktics.com", "Usuario", "Visualizador",
                          DefaultCredentials.VIEWER_PASSWORD, User.UserStatus.ACTIVE, defaultInstance, List.of("VIEWER"));
        log.info("Usuarios por defecto verificados y sincronizados");
    }

    private void ensureDefaultUser(String username, String email, String firstName, String lastName,
                                   String password, User.UserStatus status, Instance instance,
                                   List<String> roleNames) {
        if (userRepository.findByUsername(username).isPresent()) {
            log.info("Usuario por defecto ya existe, omitiendo inicialización: {}", username);
            return;
        }
        createSecureUser(username, email, firstName, lastName, password, status, instance, roleNames);
    }

    private void createSecureUser(String username, String email, String firstName, String lastName,
                                   String password, User.UserStatus status, Instance instance,
                                   List<String> roleNames) {
        try {
            passwordPolicyService.validatePassword(password);
        } catch (PasswordPolicyService.PasswordValidationException e) {
            throw new RuntimeException("Contraseña por defecto no cumple políticas de seguridad", e);
        }

        User user = User.builder()
            .username(username)
            .email(email)
            .firstName(firstName)
            .lastName(lastName)
            .passwordHash(passwordEncoder.encode(password))
            .status(status)
            .instance(instance)
            .build();

        List<Role> roles = roleRepository.findAll().stream()
            .filter(role -> roleNames.contains(role.getName()))
            .toList();
        user.setRoles(roles);

        userRepository.save(user);
        log.debug("Usuario creado: {}", username);
    }
}
