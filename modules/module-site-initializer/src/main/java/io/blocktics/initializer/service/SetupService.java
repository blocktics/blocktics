package io.blocktics.initializer.service;

import io.blocktics.auth.domain.Instance;
import io.blocktics.auth.domain.Role;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.InstanceRepository;
import io.blocktics.auth.repository.RoleRepository;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.service.DefaultCredentials;
import io.blocktics.auth.service.PasswordPolicyService;
import io.blocktics.initializer.domain.SetupForm;
import io.blocktics.initializer.domain.SiteInitializerExecution;
import io.blocktics.initializer.repository.SiteInitializerExecutionRepository;
import io.blocktics.lifecycle.AppLifecycleManager;
import io.blocktics.platform.event.InstanceInitializedEvent;
import io.blocktics.platform.event.PluginsLoadedEvent;
import io.blocktics.platform.initializer.InitializerContext;
import io.blocktics.platform.initializer.InitializerSites;
import io.blocktics.platform.initializer.SiteInitializerHandler;
import io.blocktics.registry.AppRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Orquesta la inicialización de primer arranque (wizard {@code /setup} y modo headless):
 * 1. Valida política de contraseña del SUPER_ADMIN
 * 2. Crea la Instance con el dominio elegido
 * 3. Crea el usuario SUPER_ADMIN
 * 4. Instala y habilita las apps seleccionadas vía AppRegistry + AppLifecycleManager
 * 5. Ejecuta los beans {@link SiteInitializerHandler} aplicables de forma idempotente
 * 6. Publica {@link InstanceInitializedEvent}
 */
@Service
public class SetupService {

    private static final Logger log = LoggerFactory.getLogger(SetupService.class);

    private final InstanceRepository instanceRepository;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicyService passwordPolicyService;
    private final AppRegistry appRegistry;
    private final AppLifecycleManager lifecycleManager;
    private final List<SiteInitializerHandler> initializerHandlers;
    private final SiteInitializerExecutionRepository executionRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transactionTemplate;

    private final AtomicBoolean setupCompleted = new AtomicBoolean(false);
    /** Una vez que hubo un administrador utilizable, el asistente no vuelve a abrirse. */
    private final AtomicBoolean wizardClosed = new AtomicBoolean(false);
    private final ReentrantLock setupLock = new ReentrantLock();
    /** Apps solicitadas que aún no estaban registradas, por instancia: esperan a {@link PluginsLoadedEvent}. */
    private final Map<UUID, Set<String>> appsAwaitingPlugins = new ConcurrentHashMap<>();

    @Autowired(required = false)
    private JdbcTemplate jdbcTemplate;

    public SetupService(InstanceRepository instanceRepository,
                        UserRepository userRepository,
                        RoleRepository roleRepository,
                        PasswordEncoder passwordEncoder,
                        PasswordPolicyService passwordPolicyService,
                        AppRegistry appRegistry,
                        AppLifecycleManager lifecycleManager,
                        List<SiteInitializerHandler> initializerHandlers,
                        SiteInitializerExecutionRepository executionRepository,
                        ApplicationEventPublisher eventPublisher,
                        PlatformTransactionManager transactionManager) {
        this.instanceRepository = instanceRepository;
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.passwordPolicyService = passwordPolicyService;
        this.appRegistry = appRegistry;
        this.lifecycleManager = lifecycleManager;
        this.initializerHandlers = initializerHandlers != null ? initializerHandlers : List.of();
        this.executionRepository = executionRepository;
        this.eventPublisher = eventPublisher;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * Verifica si el sistema ya fue configurado.
     * Cachea el estado positivo en memoria para evitar consultas a DB en cada request del filtro.
     */
    @Transactional(readOnly = true)
    public boolean isAlreadySetup() {
        if (setupCompleted.get()) {
            return true;
        }
        boolean activeExists = instanceRepository.findAll().stream()
                .anyMatch(i -> i.getStatus() == Instance.InstanceStatus.ACTIVE);
        if (activeExists) {
            setupCompleted.set(true);
        }
        return activeExists;
    }

    /**
     * Indica si la instalación nunca tuvo un administrador utilizable: la base está vacía o solo contiene la instancia
     * y las cuentas que siembran las migraciones V11/V13, todas con su contraseña de relleno. Ante cualquier otra
     * cuenta, o si faltan las sembradas, se considera en uso: abrir el asistente permitiría apropiarse del sitio.
     */
    @Transactional(readOnly = true)
    public boolean isPristine() {
        if (wizardClosed.get()) {
            return false;
        }
        boolean pristine = false;
        if (userRepository.count() <= DefaultCredentials.USERNAMES.size() && instanceRepository.count() <= 1) {
            List<User> users = userRepository.findAll();
            pristine = users.isEmpty()
                    ? instanceRepository.count() == 0
                    : users.stream().allMatch(DefaultCredentials::hasPlaceholder);
        }
        if (!pristine) {
            wizardClosed.set(true);
        }
        return pristine;
    }

    /**
     * Ejecuta el setup desde el asistente web. Reutiliza la instancia y la cuenta sembradas por las migraciones.
     *
     * <p>La transacción va dentro del lock y el asistente se cierra después del commit: si el commit falla no se crea
     * nada y se puede reintentar sin reiniciar; mientras tanto ninguna otra petición entra.</p>
     */
    public UUID executeWizardSetup(SetupForm form) {
        setupLock.lock();
        try {
            if (!isPristine()) {
                throw new IllegalStateException("El sistema ya fue configurado. No se puede ejecutar el setup nuevamente.");
            }
            UUID instanceId = transactionTemplate.execute(status -> {
                Instance seeded = instanceRepository.findAll().stream().findFirst().orElse(null);
                return provision(form, null, Map.of(), List.of(), seeded);
            });
            wizardClosed.set(true);
            setupCompleted.set(true);
            return instanceId;
        } finally {
            setupLock.unlock();
        }
    }

    /** Setup sin directorio de initializer ni atributos extra, sobre una base sin instancia activa. */
    @Transactional
    public UUID executeSetup(SetupForm form) {
        return executeSetup(form, null, Map.of());
    }

    /**
     * Ejecuta el setup completo con soporte para directorio externo de initializer y atributos extra
     * (usado por modo headless y blueprints declarativos).
     */
    @Transactional
    public UUID executeSetup(SetupForm form, Path initializerDir, Map<String, Object> attributes) {
        return executeSetup(form, initializerDir, attributes, List.of());
    }

    /**
     * Igual que {@link #executeSetup(SetupForm, Path, Map)}; {@code sites} da el orden de los sitios de un
     * initializer multi-sitio (lista {@code sites} del manifest).
     */
    @Transactional
    public UUID executeSetup(SetupForm form, Path initializerDir, Map<String, Object> attributes, List<String> sites) {
        setupLock.lock();
        try {
            if (isAlreadySetup()) {
                throw new IllegalStateException("El sistema ya fue configurado. No se puede ejecutar el setup nuevamente.");
            }
            UUID instanceId = provision(form, initializerDir, attributes, sites, null);
            setupCompleted.set(true);
            return instanceId;
        } finally {
            setupLock.unlock();
        }
    }

    private UUID provision(SetupForm form, Path initializerDir, Map<String, Object> attributes, List<String> sites,
                           Instance seeded) {
        String passwordHash = form.getEncodedAdminPassword();
        if (passwordHash == null) {
            validateAdminPassword(form.getAdminPassword());
            passwordHash = passwordEncoder.encode(form.getAdminPassword());
        }

        log.info("Iniciando setup de primer arranque: sitio='{}', dominio='{}', blueprint='{}'",
                form.getSiteName(), form.getDomain(), form.getBlueprintId());

        // 1. Crear la instancia o reutilizar la que siembran las migraciones
        Instance instance = seeded != null ? seeded : new Instance();
        instance.setDomain(form.getDomain().trim().toLowerCase());
        instance.setName(form.getSiteName().trim());
        instance.setDescription(form.getDescription());
        instance.setStatus(Instance.InstanceStatus.ACTIVE);
        instance = instanceRepository.save(instance);
        log.info("Instancia {}: {}", seeded != null ? "sembrada reutilizada" : "creada", instance.getId());

        // 2. Crear usuario SUPER_ADMIN
        Role superAdminRole = resolveSuperAdminRole();

        String username = form.getAdminUsername().trim();
        User admin = seeded == null ? new User()
                : userRepository.findByUsernameIn(List.of(username)).stream().findFirst().orElseGet(User::new);
        admin.setUsername(username);
        admin.setEmail(form.getAdminEmail().trim().toLowerCase());
        admin.setPasswordHash(passwordHash);
        admin.setFirstName("Admin");
        admin.setLastName(form.getOrganizationName() != null ? form.getOrganizationName().trim() : form.getSiteName().trim());
        admin.setStatus(User.UserStatus.ACTIVE);
        admin.setInstance(instance);
        admin.setOrganizationId(seeded != null ? resolveExistingOrganizationId(null) : instance.getId());
        admin.setLocale(form.getLocale() != null ? form.getLocale() : "es-CO");
        admin.setTimezone(form.getTimezone() != null ? form.getTimezone() : "America/Bogota");
        admin.setRoles(List.of(superAdminRole));

        admin = userRepository.save(admin);
        log.info("Usuario SUPER_ADMIN creado: {}", admin.getUsername());

        // 3. Asignar owner a la instancia
        instance.setOwner(admin);
        instanceRepository.save(instance);

        // 4. Instalar y habilitar apps seleccionadas
        UUID instanceId = instance.getId();
        installApps(form.resolveAppsToInstall(), instanceId);

        // 5. Ejecutar SiteInitializerHandlers registrados en orden determinista
        Map<String, Object> enrichedAttributes = new java.util.HashMap<>(attributes != null ? attributes : Map.of());
        if (admin.getId() != null) {
            enrichedAttributes.putIfAbsent("ownerUserId", admin.getId());
        }
        if (admin.getOrganizationId() != null) {
            enrichedAttributes.putIfAbsent("organizationId", admin.getOrganizationId());
        }
        InitializerContext ctx = new InitializerContext(
                instanceId,
                instance.getDomain(),
                instance.getName(),
                admin.getLocale(),
                admin.getTimezone(),
                form.getBlueprintId(),
                form.isLoadDemoData(),
                initializerDir,
                enrichedAttributes
        );
        List<String> executedHandlers = runInitializerHandlers(ctx, sites);

        // 6. Publicar evento de dominio
        eventPublisher.publishEvent(new InstanceInitializedEvent(
                instanceId,
                instance.getDomain(),
                instance.getName(),
                form.getBlueprintId(),
                executedHandlers
        ));

        log.info("Setup completado exitosamente para instancia {} (handlers ejecutados: {})",
                instanceId, executedHandlers.size());
        return instanceId;
    }

    /**
     * Convierte la cuenta configurada en el workspace en el SUPER_ADMIN de una instalación nueva (RULE-SETUP-002).
     *
     * <p>Las migraciones dejan una instancia activa y cuentas con contraseña de relleno, así que la provisión desde
     * archivos no pasa por {@link #executeSetup(SetupForm)}: sin este paso nadie podría administrar la plataforma. Solo
     * actúa mientras nunca hubo un administrador utilizable; después, los roles los decide quien administra.</p>
     *
     * @return {@code true} si creó el administrador
     */
    public boolean provisionFirstAdmin(SetupForm form) {
        if (isBlank(form.getAdminUsername()) || isBlank(form.getAdminPassword())) {
            return false;
        }
        setupLock.lock();
        try {
            // La transacción va dentro del lock, igual que en el asistente: nadie entra antes del commit
            boolean created = Boolean.TRUE.equals(transactionTemplate.execute(status -> createFirstAdmin(form)));
            if (created) {
                wizardClosed.set(true);
            }
            return created;
        } finally {
            setupLock.unlock();
        }
    }

    private boolean createFirstAdmin(SetupForm form) {
        if (!isPristine()) {
            return false;
        }
        Instance instance = instanceRepository.findAll().stream()
                .filter(i -> i.getStatus() == Instance.InstanceStatus.ACTIVE)
                .findFirst()
                .orElse(null);
        if (instance == null) {
            return false;
        }
        validateAdminPassword(form.getAdminPassword());

        String username = form.getAdminUsername().trim();
        User admin = userRepository.findAll().stream()
                .filter(u -> username.equalsIgnoreCase(u.getUsername()))
                .findFirst()
                .orElseGet(() -> newAdmin(username, form, instance));
        if (!isBlank(form.getAdminEmail())) {
            admin.setEmail(form.getAdminEmail().trim().toLowerCase());
        }
        admin.setPasswordHash(passwordEncoder.encode(form.getAdminPassword()));
        admin.setStatus(User.UserStatus.ACTIVE);
        List<Role> roles = new ArrayList<>(admin.getRoles() != null ? admin.getRoles() : List.of());
        if (roles.stream().noneMatch(role -> "SUPER_ADMIN".equals(role.getName()))) {
            roles.add(resolveSuperAdminRole());
        }
        admin.setRoles(roles);
        admin = userRepository.save(admin);
        if (instance.hasSeededName() && !isBlank(form.getSiteName())) {
            instance.setName(form.getSiteName().trim());
        }
        if (instance.getOwner() == null) {
            instance.setOwner(admin);
        }
        instanceRepository.save(instance);
        log.info("Instalación nueva: '{}' es el SUPER_ADMIN de la plataforma", username);
        return true;
    }

    private User newAdmin(String username, SetupForm form, Instance instance) {
        if (isBlank(form.getAdminEmail())) {
            throw new IllegalStateException(
                    "Propiedad obligatoria faltante para crear el administrador: blocktics.initializer.admin-email");
        }
        User admin = new User();
        admin.setUsername(username);
        admin.setFirstName("Admin");
        admin.setLastName(!isBlank(form.getOrganizationName()) ? form.getOrganizationName().trim() : instance.getName());
        admin.setInstance(instance);
        admin.setOrganizationId(resolveExistingOrganizationId(null));
        admin.setLocale(!isBlank(form.getLocale()) ? form.getLocale() : "es-CO");
        admin.setTimezone(!isBlank(form.getTimezone()) ? form.getTimezone() : "America/Bogota");
        return admin;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * Ejecuta los {@link SiteInitializerHandler} aún pendientes contra la instancia activa existente.
     * Permite provisionar un Site Initializer declarativo de workspace aunque Flyway haya creado
     * la instancia/organización por defecto en la migración inicial. Es idempotente vía
     * {@code site_initializer_executions}.
     */
    @Transactional
    public List<String> runPendingInitializers(SetupForm form, Path initializerDir, Map<String, Object> attributes) {
        return runPendingInitializers(form, initializerDir, attributes, List.of());
    }

    /** Igual que {@link #runPendingInitializers(SetupForm, Path, Map)} con el orden de sitios del manifest. */
    @Transactional
    public List<String> runPendingInitializers(SetupForm form, Path initializerDir, Map<String, Object> attributes,
                                               List<String> sites) {
        setupLock.lock();
        try {
            Instance instance = instanceRepository.findAll().stream()
                    .filter(i -> i.getStatus() == Instance.InstanceStatus.ACTIVE)
                    .findFirst()
                    .orElse(null);
            if (instance == null) {
                return List.of();
            }

            UUID instanceId = instance.getId();
            installApps(form.resolveAppsToInstall(), instanceId);

            User owner = instance.getOwner();
            if (owner == null) {
                owner = userRepository.findAll().stream()
                        .filter(u -> u.getInstance() != null && instanceId.equals(u.getInstance().getId()))
                        .findFirst()
                        .orElseGet(() -> userRepository.findAll().stream().findFirst().orElse(null));
            }

            Map<String, Object> enrichedAttributes = new java.util.HashMap<>(attributes != null ? attributes : Map.of());
            if (owner != null && owner.getId() != null) {
                enrichedAttributes.putIfAbsent("ownerUserId", owner.getId());
            }
            UUID resolvedOrgId = resolveExistingOrganizationId(owner != null ? owner.getOrganizationId() : null);
            if (resolvedOrgId != null) {
                enrichedAttributes.putIfAbsent("organizationId", resolvedOrgId);
            }

            String locale = form.getLocale() != null && !form.getLocale().isBlank()
                    ? form.getLocale()
                    : (owner != null && owner.getLocale() != null ? owner.getLocale() : "es-CO");
            String timezone = form.getTimezone() != null && !form.getTimezone().isBlank()
                    ? form.getTimezone()
                    : (owner != null && owner.getTimezone() != null ? owner.getTimezone() : "America/Bogota");

            InitializerContext ctx = new InitializerContext(
                    instanceId,
                    form.getDomain() != null && !form.getDomain().isBlank() ? form.getDomain().trim().toLowerCase() : instance.getDomain(),
                    form.getSiteName() != null && !form.getSiteName().isBlank() ? form.getSiteName().trim() : instance.getName(),
                    locale,
                    timezone,
                    form.getBlueprintId(),
                    form.isLoadDemoData(),
                    initializerDir,
                    enrichedAttributes
            );
            List<String> executed = runInitializerHandlers(ctx, sites, false);
            if (!executed.isEmpty()) {
                syncHeadlessAdminCredentials(form, instance, resolvedOrgId);
                log.info("Handlers de Site Initializer ejecutados sobre instancia {}: {}", instanceId, executed);
            }
            return executed;
        } finally {
            setupLock.unlock();
        }
    }

    private void syncHeadlessAdminCredentials(SetupForm form, Instance instance, UUID orgId) {
        if (form.getAdminUsername() == null || form.getAdminUsername().isBlank()
                || form.getAdminPassword() == null || form.getAdminPassword().isBlank()) {
            return;
        }
        try {
            String username = form.getAdminUsername().trim();
            User existing = userRepository.findAll().stream()
                    .filter(u -> username.equalsIgnoreCase(u.getUsername()))
                    .filter(u -> u.getInstance() != null && instance.getId().equals(u.getInstance().getId()))
                    .findFirst()
                    .orElse(null);
            if (existing == null) {
                log.warn("El administrador '{}' del workspace no existe en la instancia '{}': no se sincronizan credenciales",
                        username, instance.getDomain());
            } else {
                // Desactivada solo por conservar la credencial inicial (RULE-USER-004): con una propia vuelve a servir
                if (existing.getStatus() == User.UserStatus.INACTIVE
                        && DefaultCredentials.isUsedBy(existing, passwordEncoder)) {
                    existing.setStatus(User.UserStatus.ACTIVE);
                }
                existing.setPasswordHash(passwordEncoder.encode(form.getAdminPassword()));
                if (form.getAdminEmail() != null && !form.getAdminEmail().isBlank()) {
                    existing.setEmail(form.getAdminEmail().trim().toLowerCase());
                }
                userRepository.save(existing);
                log.info("Credenciales de administrador '{}' sincronizadas desde configuración del workspace", username);
            }
        } catch (Exception e) {
            log.warn("No se pudieron sincronizar credenciales admin del workspace: {}", e.getMessage());
        }
    }

    private UUID resolveExistingOrganizationId(UUID preferredOrgId) {
        if (jdbcTemplate == null) {
            return preferredOrgId;
        }
        try {
            if (preferredOrgId != null) {
                Integer count = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM organizations WHERE id = ?", Integer.class, preferredOrgId);
                if (count != null && count > 0) {
                    return preferredOrgId;
                }
            }
            List<UUID> orgIds = jdbcTemplate.query(
                    "SELECT id FROM organizations ORDER BY created_at ASC LIMIT 1",
                    (rs, rowNum) -> rs.getObject("id", UUID.class));
            if (!orgIds.isEmpty() && orgIds.get(0) != null) {
                return orgIds.get(0);
            }
        } catch (Exception e) {
            log.warn("No se pudo consultar tabla organizations: {}", e.getMessage());
        }
        return preferredOrgId;
    }

    private void validateAdminPassword(String password) {
        try {
            passwordPolicyService.validatePassword(password);
        } catch (PasswordPolicyService.PasswordValidationException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
    }

    private Role resolveSuperAdminRole() {
        return roleRepository.findByNameAndInstanceIdIsNull("SUPER_ADMIN")
                .orElseThrow(() -> new IllegalStateException(
                        "Rol SUPER_ADMIN no encontrado. Verificar bootstrap de roles o migración Flyway."));
    }

    private void installApps(List<String> requestedApps, UUID instanceId) {
        for (String appName : requestedApps) {
            if (!appRegistry.isInstalled(appName)) {
                log.info("App '{}' solicitada en setup aún no registrada — se activará cuando carguen los plugins", appName);
                appsAwaitingPlugins.computeIfAbsent(instanceId, id -> new CopyOnWriteArraySet<>()).add(appName);
                continue;
            }
            installAndEnable(appName, instanceId);
        }
    }

    private void installAndEnable(String appName, UUID instanceId) {
        try {
            lifecycleManager.install(appName, instanceId, Map.of());
            lifecycleManager.enable(appName, instanceId);
            log.info("App instalada y habilitada: '{}' para instancia {}", appName, instanceId);
        } catch (Exception e) {
            log.warn("No se pudo instalar app '{}' para instancia {}: {}", appName, instanceId, e.getMessage());
        }
    }

    /**
     * Activa las apps solicitadas que viajan en plugins de disco: el setup corre antes de que se carguen.
     * Solo la primera vez: si ya hay registro de la app, manda lo que decidió el administrador en Lifecycle.
     */
    @EventListener(PluginsLoadedEvent.class)
    @Order(10)
    public void installAppsAwaitingPlugins() {
        appsAwaitingPlugins.forEach((instanceId, apps) -> {
            for (String appName : apps) {
                if (!appRegistry.isInstalled(appName)) {
                    log.warn("App '{}' solicitada en setup pero ningún módulo cargado la aporta — se omite", appName);
                } else if (lifecycleManager.findInstallationOpt(appName, instanceId).isEmpty()) {
                    installAndEnable(appName, instanceId);
                }
            }
        });
        appsAwaitingPlugins.clear();
    }

    /**
     * Re-sincroniza los Site Initializers sobre la instancia activa.
     *
     * @param force si es {@code true}, vuelve a ejecutar todos los handlers aplicables
     *              (ideal para reflejar cambios del {@code initializer/} sin scripts externos);
     *              si es {@code false}, ejecuta solo handlers pendientes.
     */
    @Transactional
    public List<String> resyncInitializers(SetupForm form, Path initializerDir,
                                           Map<String, Object> attributes, List<String> sites,
                                           boolean force) {
        if (!force) {
            return runPendingInitializers(form, initializerDir, attributes, sites);
        }
        setupLock.lock();
        try {
            if (initializerDir == null || !java.nio.file.Files.isDirectory(initializerDir)) {
                throw new IllegalArgumentException("Directorio de initializer no disponible: " + initializerDir);
            }
            Instance instance = instanceRepository.findAll().stream()
                    .filter(i -> i.getStatus() == Instance.InstanceStatus.ACTIVE)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("No existe una instancia activa para re-sincronizar"));

            UUID instanceId = instance.getId();
            User owner = instance.getOwner();
            if (owner == null) {
                owner = userRepository.findAll().stream()
                        .filter(u -> u.getInstance() != null && instanceId.equals(u.getInstance().getId()))
                        .findFirst()
                        .orElseGet(() -> userRepository.findAll().stream().findFirst().orElse(null));
            }

            Map<String, Object> enrichedAttributes = new java.util.HashMap<>(attributes != null ? attributes : Map.of());
            if (owner != null && owner.getId() != null) {
                enrichedAttributes.putIfAbsent("ownerUserId", owner.getId());
            }
            UUID resolvedOrgId = resolveExistingOrganizationId(owner != null ? owner.getOrganizationId() : null);
            if (resolvedOrgId != null) {
                enrichedAttributes.putIfAbsent("organizationId", resolvedOrgId);
            }

            String locale = form != null && form.getLocale() != null && !form.getLocale().isBlank()
                    ? form.getLocale() : "es-CO";
            String timezone = form != null && form.getTimezone() != null && !form.getTimezone().isBlank()
                    ? form.getTimezone() : "America/Bogota";

            InitializerContext ctx = new InitializerContext(
                    instanceId,
                    instance.getDomain(),
                    instance.getName(),
                    locale,
                    timezone,
                    form != null ? form.getBlueprintId() : null,
                    form != null && form.isLoadDemoData(),
                    initializerDir,
                    enrichedAttributes
            );
            List<String> executed = runInitializerHandlers(ctx, sites, true);
            log.info("Re-sync forzado de Site Initializer sobre instancia {}: {}", instanceId, executed);
            return executed;
        } finally {
            setupLock.unlock();
        }
    }

    /**
     * Ejecuta los handlers en orden. En un initializer multi-sitio, los handlers {@code perSite()} se
     * ejecutan una vez por carpeta de sitio (en el orden de {@code sites}) y se registran como
     * {@code id@carpeta}; los demás, una sola vez con el directorio raíz.
     */
    private List<String> runInitializerHandlers(InitializerContext ctx, List<String> sites) {
        return runInitializerHandlers(ctx, sites, false);
    }

    private List<String> runInitializerHandlers(InitializerContext ctx, List<String> sites, boolean force) {
        List<SiteInitializerHandler> ordered = initializerHandlers.stream()
                .sorted(Comparator.comparingInt(SiteInitializerHandler::order))
                .toList();
        List<InitializerSites.SiteDir> siteDirs = InitializerSites.discover(ctx.initializerDir(), sites);
        if (!siteDirs.isEmpty()) {
            log.info("Initializer multi-sitio en {}: {}", ctx.initializerDir(),
                    siteDirs.stream().map(InitializerSites.SiteDir::key).toList());
        }

        List<String> executed = new ArrayList<>();
        for (SiteInitializerHandler handler : ordered) {
            if (handler.perSite() && !siteDirs.isEmpty()) {
                for (InitializerSites.SiteDir site : siteDirs) {
                    runHandler(handler, handler.id() + "@" + site.key(), ctx.forSite(site.key(), site.dir()), executed, force);
                }
            } else {
                runHandler(handler, handler.id(), ctx, executed, force);
            }
        }
        return executed;
    }

    private void runHandler(SiteInitializerHandler handler, String executionId, InitializerContext ctx, List<String> executed, boolean force) {
        if (!force && executionRepository.existsByInstanceIdAndHandlerIdAndStatus(
                ctx.instanceId(), executionId, SiteInitializerExecution.Status.SUCCESS)) {
            log.debug("Handler '{}' ya ejecutado en instancia {} — omitiendo", executionId, ctx.instanceId());
            return;
        }
        if (!handler.supports(ctx)) {
            log.debug("Handler '{}' no aplica al contexto (blueprint='{}') — omitiendo",
                    executionId, ctx.blueprintId());
            return;
        }

        // Se lee antes de ejecutar: si el handler deja la transacción abortada, ya no se podría consultar.
        SiteInitializerExecution previous = executionRepository
                .findByInstanceIdAndHandlerId(ctx.instanceId(), executionId).orElse(null);
        try {
            log.info("Ejecutando SiteInitializerHandler '{}' v{} (order={})",
                    executionId, handler.version(), handler.order());
            handler.initialize(ctx);
            recordExecution(previous, SiteInitializerExecution.success(
                    ctx.instanceId(), executionId, handler.version(), ctx.blueprintId()));
            executed.add(executionId);
        } catch (Exception e) {
            log.error("Error ejecutando SiteInitializerHandler '{}': {}", executionId, e.getMessage(), e);
            recordExecution(previous, SiteInitializerExecution.failed(
                    ctx.instanceId(), executionId, handler.version(), ctx.blueprintId(), e.getMessage()));
            throw new IllegalStateException("Falló SiteInitializerHandler '" + executionId + "': " + e.getMessage(), e);
        }
    }

    private void recordExecution(SiteInitializerExecution previous, SiteInitializerExecution latest) {
        executionRepository.save(previous != null ? previous.updateFrom(latest) : latest);
    }
}
