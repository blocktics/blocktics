package io.blocktics.initializer.service;

import io.blocktics.auth.domain.Instance;
import io.blocktics.auth.domain.Role;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.InstanceRepository;
import io.blocktics.auth.repository.RoleRepository;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.service.PasswordPolicyService;
import io.blocktics.initializer.domain.SetupForm;
import io.blocktics.initializer.domain.SiteInitializerExecution;
import io.blocktics.initializer.repository.SiteInitializerExecutionRepository;
import io.blocktics.lifecycle.AppLifecycleManager;
import io.blocktics.lifecycle.domain.AppInstallation;
import io.blocktics.platform.event.InstanceInitializedEvent;
import io.blocktics.platform.initializer.InitializerContext;
import io.blocktics.platform.initializer.SiteInitializerHandler;
import io.blocktics.registry.AppRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionSystemException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SetupServiceTest {

    @Mock private InstanceRepository instanceRepository;
    @Mock private UserRepository userRepository;
    @Mock private RoleRepository roleRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private PasswordPolicyService passwordPolicyService;
    @Mock private AppRegistry appRegistry;
    @Mock private AppLifecycleManager lifecycleManager;
    @Mock private SiteInitializerExecutionRepository executionRepository;
    @Mock private ApplicationEventPublisher eventPublisher;
    @Mock private PlatformTransactionManager transactionManager;

    @Test
    void isAlreadySetupCachesPositiveResult() {
        Instance active = Instance.builder()
                .domain("clinica.local")
                .name("Clinica")
                .status(Instance.InstanceStatus.ACTIVE)
                .build();
        when(instanceRepository.findAll()).thenReturn(List.of(active));

        SetupService service = createService(List.of());

        assertThat(service.isAlreadySetup()).isTrue();
        assertThat(service.isAlreadySetup()).isTrue();

        verify(instanceRepository, times(1)).findAll();
    }

    @Test
    void executeSetupOrchestratesAppsOrderedHandlersAndPublishesEvent() throws Exception {
        UUID instanceId = UUID.randomUUID();
        when(instanceRepository.findAll()).thenReturn(List.of());
        when(instanceRepository.save(any(Instance.class))).thenAnswer(inv -> {
            Instance inst = inv.getArgument(0);
            if (inst.getId() == null) {
                inst.setId(instanceId);
            }
            return inst;
        });
        when(roleRepository.findByNameAndInstanceIdIsNull("SUPER_ADMIN")).thenReturn(Optional.of(Role.builder().name("SUPER_ADMIN").build()));
        when(passwordEncoder.encode("StrongPass!2026")).thenReturn("encoded-hash");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(appRegistry.isInstalled("cms")).thenReturn(true);
        when(appRegistry.isInstalled("catalog")).thenReturn(false);
        when(executionRepository.existsByInstanceIdAndHandlerIdAndStatus(any(), any(), eq(SiteInitializerExecution.Status.SUCCESS)))
                .thenReturn(false);

        List<String> orderLog = new ArrayList<>();
        SiteInitializerHandler second = new TestHandler("clinica:servicios", 50, true, orderLog);
        SiteInitializerHandler first = new TestHandler("clinica:roles", 10, true, orderLog);
        SiteInitializerHandler skipped = new TestHandler("academic:cursos", 20, false, orderLog);

        SetupService service = createService(List.of(second, first, skipped));

        SetupForm form = new SetupForm();
        form.setSiteName("Clinica Dental Ejemplo");
        form.setOrganizationName("Clinica Dental");
        form.setDomain("clinica.example.com");
        form.setBlueprintId("clinica-dental");
        form.setAdminUsername("admin");
        form.setAdminEmail("admin@clinica.example.com");
        form.setAdminPassword("StrongPass!2026");
        form.setAdminPasswordConfirm("StrongPass!2026");
        form.setInstallCms(true);
        form.setInstallCatalog(true);

        UUID createdId = service.executeSetup(form);

        assertThat(createdId).isEqualTo(instanceId);
        assertThat(orderLog).containsExactly("clinica:roles", "clinica:servicios");

        verify(passwordPolicyService).validatePassword("StrongPass!2026");
        verify(lifecycleManager).install("cms", instanceId, Map.of());
        verify(lifecycleManager).enable("cms", instanceId);
        verify(executionRepository, times(2)).save(any(SiteInitializerExecution.class));

        ArgumentCaptor<InstanceInitializedEvent> eventCaptor = ArgumentCaptor.forClass(InstanceInitializedEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        assertThat(eventCaptor.getValue().tenantId()).isEqualTo(instanceId);
        assertThat(eventCaptor.getValue().blueprintId()).isEqualTo("clinica-dental");
        assertThat(eventCaptor.getValue().executedHandlers()).containsExactly("clinica:roles", "clinica:servicios");
    }

    @Test
    void appsFromDiskPluginsAreActivatedInOrderOncePluginsAreLoaded(@TempDir Path root) {
        UUID instanceId = UUID.randomUUID();
        SetupService service = requestAppsBeforePluginsLoad(instanceId, root, "spaces-core", "hospitality", "ausente");
        verify(lifecycleManager, never()).install(any(), any(), any());

        when(appRegistry.isInstalled("spaces-core")).thenReturn(true);
        when(appRegistry.isInstalled("hospitality")).thenReturn(true);
        when(lifecycleManager.findInstallationOpt(any(), eq(instanceId))).thenReturn(Optional.empty());
        service.installAppsAwaitingPlugins();
        service.installAppsAwaitingPlugins();

        InOrder order = inOrder(lifecycleManager);
        order.verify(lifecycleManager).install("spaces-core", instanceId, Map.of());
        order.verify(lifecycleManager).enable("spaces-core", instanceId);
        order.verify(lifecycleManager).install("hospitality", instanceId, Map.of());
        order.verify(lifecycleManager).enable("hospitality", instanceId);
        verify(lifecycleManager, never()).install(eq("ausente"), any(), any());
    }

    @Test
    void appDisabledByAnAdministratorStaysDisabledAfterARestart(@TempDir Path root) {
        UUID instanceId = UUID.randomUUID();
        SetupService service = requestAppsBeforePluginsLoad(instanceId, root, "rentals");

        when(appRegistry.isInstalled("rentals")).thenReturn(true);
        when(lifecycleManager.findInstallationOpt("rentals", instanceId)).thenReturn(Optional.of(new AppInstallation()));
        service.installAppsAwaitingPlugins();

        verify(lifecycleManager, never()).install(any(), any(), any());
        verify(lifecycleManager, never()).enable(any(), any());
    }

    private SetupService requestAppsBeforePluginsLoad(UUID instanceId, Path root, String... apps) {
        Instance active = Instance.builder().domain("hotel.local").name("Hotel")
                .status(Instance.InstanceStatus.ACTIVE).build();
        active.setId(instanceId);
        when(instanceRepository.findAll()).thenReturn(List.of(active));
        SetupForm form = new SetupForm();
        form.setInstallCms(false);
        form.setInstallCatalog(false);
        form.setSelectedApps(List.of(apps));
        SetupService service = createService(List.of());
        service.runPendingInitializers(form, root, Map.of());
        return service;
    }

    @Test
    void multiSiteInitializerRunsPerSiteHandlersOncePerFolderInManifestOrder(@TempDir Path root) throws Exception {
        for (String key : List.of("portal", "kiosco", "jardin")) {
            Files.createDirectories(root.resolve(key));
            Files.writeString(root.resolve(key).resolve("site.json"), "{}");
        }
        UUID instanceId = UUID.randomUUID();
        Instance active = Instance.builder().domain("grupo.local").name("Grupo")
                .status(Instance.InstanceStatus.ACTIVE).build();
        active.setId(instanceId);
        when(instanceRepository.findAll()).thenReturn(List.of(active));
        when(executionRepository.existsByInstanceIdAndHandlerIdAndStatus(any(), any(), eq(SiteInitializerExecution.Status.SUCCESS)))
                .thenAnswer(inv -> "cms:site@kiosco".equals(inv.getArgument(1)));

        List<String> runs = new ArrayList<>();
        SiteInitializerHandler perSite = new PerSiteHandler("cms:site", runs);
        SiteInitializerHandler instanceLevel = new TestHandler("roles", 10, true, runs);

        SetupForm form = new SetupForm();
        List<String> executed = createService(List.of(perSite, instanceLevel))
                .runPendingInitializers(form, root, Map.of(), List.of("portal"));

        assertThat(runs).containsExactly("roles", "cms:site:portal", "cms:site:jardin");
        assertThat(executed).containsExactly("roles", "cms:site@portal", "cms:site@jardin");
    }

    @Test
    void singleSiteInitializerKeepsPlainHandlerId(@TempDir Path root) throws Exception {
        Files.writeString(root.resolve("site.json"), "{}");
        Instance active = Instance.builder().domain("clinica.local").name("Clinica")
                .status(Instance.InstanceStatus.ACTIVE).build();
        active.setId(UUID.randomUUID());
        when(instanceRepository.findAll()).thenReturn(List.of(active));
        when(executionRepository.existsByInstanceIdAndHandlerIdAndStatus(any(), any(), eq(SiteInitializerExecution.Status.SUCCESS)))
                .thenReturn(false);

        List<String> runs = new ArrayList<>();
        List<String> executed = createService(List.of(new PerSiteHandler("cms:site", runs)))
                .runPendingInitializers(new SetupForm(), root, Map.of());

        assertThat(executed).containsExactly("cms:site");
        assertThat(runs).containsExactly("cms:site:null");
    }

    @Test
    void headlessCredentialsReactivateAnAccountDisabledForItsInitialPassword(@TempDir Path root) {
        User placeholder = syncHeadlessAdmin(root, "$2a$12$a1B2c3D4e5F6g7H8i9J0ku1A2B3C4D5E6F7G8H9I0J1K2L3M4N5O6");
        assertThat(placeholder.getStatus()).isEqualTo(User.UserStatus.ACTIVE);
        assertThat(placeholder.getPasswordHash()).isEqualTo("encoded-hash");
    }

    @Test
    void headlessCredentialsDoNotReactivateAnAccountDisabledByAnAdministrator(@TempDir Path root) {
        User disabled = syncHeadlessAdmin(root, "hash-propio");
        assertThat(disabled.getStatus()).isEqualTo(User.UserStatus.INACTIVE);
    }

    private User syncHeadlessAdmin(Path root, String currentHash) {
        Instance active = Instance.builder().domain("clinica.local").name("Clinica")
                .status(Instance.InstanceStatus.ACTIVE).build();
        active.setId(UUID.randomUUID());
        User admin = User.builder().id(UUID.randomUUID()).username("admin").passwordHash(currentHash)
                .status(User.UserStatus.INACTIVE).instance(active).build();
        when(instanceRepository.findAll()).thenReturn(List.of(active));
        when(userRepository.findAll()).thenReturn(List.of(admin));
        when(passwordEncoder.encode("StrongPass!2026")).thenReturn("encoded-hash");
        when(executionRepository.existsByInstanceIdAndHandlerIdAndStatus(any(), any(), eq(SiteInitializerExecution.Status.SUCCESS)))
                .thenReturn(false);
        SetupForm form = new SetupForm();
        form.setAdminUsername("admin");
        form.setAdminPassword("StrongPass!2026");
        createService(List.of(new TestHandler("roles", 10, true, new ArrayList<>())))
                .runPendingInitializers(form, root, Map.of());
        return admin;
    }

    private Instance activeInstance() {
        Instance active = Instance.builder().domain("clinica.local").name("Clinica")
                .status(Instance.InstanceStatus.ACTIVE).build();
        active.setId(UUID.randomUUID());
        when(instanceRepository.findAll()).thenReturn(List.of(active));
        return active;
    }

    @Test
    void forcedResyncUpdatesTheExistingExecutionRecord(@TempDir Path root) {
        Instance active = activeInstance();
        SiteInitializerExecution previous = SiteInitializerExecution.failed(active.getId(), "roles", "0.1", null, "error viejo");
        when(executionRepository.findByInstanceIdAndHandlerId(active.getId(), "roles")).thenReturn(Optional.of(previous));

        List<String> executed = createService(List.of(new TestHandler("roles", 10, true, new ArrayList<>())))
                .resyncInitializers(new SetupForm(), root, Map.of(), List.of(), true);

        assertThat(executed).containsExactly("roles");
        verify(executionRepository).save(org.mockito.ArgumentMatchers.same(previous));
        assertThat(previous.getStatus()).isEqualTo(SiteInitializerExecution.Status.SUCCESS);
        assertThat(previous.getErrorMessage()).isNull();
        assertThat(previous.getHandlerVersion()).isNotEqualTo("0.1");
    }

    @Test
    void failedResyncKeepsTheOriginalError(@TempDir Path root) {
        Instance active = activeInstance();
        SiteInitializerExecution previous = SiteInitializerExecution.success(active.getId(), "roles", "0.1", null);
        when(executionRepository.findByInstanceIdAndHandlerId(active.getId(), "roles")).thenReturn(Optional.of(previous));
        SiteInitializerHandler broken = new SiteInitializerHandler() {
            @Override
            public String id() {
                return "roles";
            }

            @Override
            public void initialize(InitializerContext ctx) {
                throw new IllegalStateException("contenido inválido");
            }
        };

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> createService(List.of(broken))
                        .resyncInitializers(new SetupForm(), root, Map.of(), List.of(), true))
                .hasMessageContaining("contenido inválido");

        verify(executionRepository).save(org.mockito.ArgumentMatchers.same(previous));
        assertThat(previous.getStatus()).isEqualTo(SiteInitializerExecution.Status.FAILED);
    }

    private static final String PLACEHOLDER = "$2a$12$a1B2c3D4e5F6g7H8i9J0ku1A2B3C4D5E6F7G8H9I0J1K2L3M4N5O6";

    private void database(List<Instance> instances, User... users) {
        lenient().when(instanceRepository.count()).thenReturn((long) instances.size());
        lenient().when(instanceRepository.findAll()).thenReturn(instances);
        lenient().when(userRepository.count()).thenReturn((long) users.length);
        lenient().when(userRepository.findAll()).thenReturn(List.of(users));
    }

    private static Instance seededInstance() {
        Instance seeded = Instance.builder().domain("localhost").name("Default")
                .status(Instance.InstanceStatus.ACTIVE).build();
        seeded.setId(UUID.randomUUID());
        return seeded;
    }

    private static User account(String username, String hash) {
        return User.builder().id(UUID.randomUUID()).username(username).passwordHash(hash)
                .status(User.UserStatus.INACTIVE).build();
    }

    @Test
    void databaseWithOnlySeededAccountsIsPristine() {
        database(List.of(seededInstance()), account("admin", PLACEHOLDER), account("editor", PLACEHOLDER));
        assertThat(createService(List.of()).isPristine()).isTrue();
    }

    @Test
    void anyOtherAccountOrPasswordClosesTheWizardForGood() {
        SetupService service = createService(List.of());
        database(List.of(seededInstance()), account("admin", "hash-propio"), account("editor", PLACEHOLDER));
        assertThat(service.isPristine()).isFalse();
        database(List.of(seededInstance()), account("admin", PLACEHOLDER));
        assertThat(service.isPristine()).isFalse();

        database(List.of(seededInstance()), account("maria", PLACEHOLDER));
        assertThat(createService(List.of()).isPristine()).isFalse();
        database(List.of(seededInstance()));
        assertThat(createService(List.of()).isPristine()).isFalse();
        database(List.of(seededInstance(), seededInstance()), account("admin", PLACEHOLDER));
        assertThat(createService(List.of()).isPristine()).isFalse();
    }

    @Test
    void wizardReusesTheSeededInstanceAndAccountAndRunsOnlyOnce() {
        Instance seeded = seededInstance();
        User admin = account("admin", PLACEHOLDER);
        database(List.of(seeded), admin);
        when(userRepository.findByUsernameIn(List.of("admin"))).thenReturn(List.of(admin));
        when(instanceRepository.save(any(Instance.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(roleRepository.findByNameAndInstanceIdIsNull("SUPER_ADMIN"))
                .thenReturn(Optional.of(Role.builder().name("SUPER_ADMIN").build()));
        when(passwordEncoder.encode("StrongPass!2026")).thenReturn("encoded-hash");

        SetupForm form = new SetupForm();
        form.setSiteName("Mi sitio");
        form.setOrganizationName("Mi organización");
        form.setDomain("Sitio.example.com");
        form.setAdminUsername("admin");
        form.setAdminEmail("ana@sitio.example.com");
        form.setAdminPassword("StrongPass!2026");
        form.setInstallCms(false);
        form.setInstallCatalog(false);

        SetupService service = createService(List.of());
        assertThat(service.executeWizardSetup(form)).isEqualTo(seeded.getId());

        assertThat(seeded.getDomain()).isEqualTo("sitio.example.com");
        assertThat(seeded.getOwner()).isSameAs(admin);
        assertThat(admin.getStatus()).isEqualTo(User.UserStatus.ACTIVE);
        assertThat(admin.getPasswordHash()).isEqualTo("encoded-hash");
        assertThat(admin.getRoles()).extracting(Role::getName).containsExactly("SUPER_ADMIN");
        assertThatThrownBy(() -> service.executeWizardSetup(form)).isInstanceOf(IllegalStateException.class);
    }

    private static SetupForm workspaceAdmin(String username) {
        SetupForm form = new SetupForm();
        form.setAdminUsername(username);
        form.setAdminEmail("Ana@sitio.example.com");
        form.setAdminPassword("StrongPass!2026");
        return form;
    }

    private void canSaveASuperAdmin() {
        when(roleRepository.findByNameAndInstanceIdIsNull("SUPER_ADMIN"))
                .thenReturn(Optional.of(Role.builder().name("SUPER_ADMIN").build()));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(passwordEncoder.encode("StrongPass!2026")).thenReturn("encoded-hash");
    }

    @Test
    void workspaceAdminBecomesTheFirstSuperAdminOnlyOnce() {
        Instance seeded = seededInstance();
        User admin = account("admin", PLACEHOLDER);
        admin.setRoles(List.of(Role.builder().name("ADMIN").build()));
        User superadmin = account("superadmin", PLACEHOLDER);
        database(List.of(seeded), admin, superadmin);
        canSaveASuperAdmin();

        SetupService service = createService(List.of());
        assertThat(service.provisionFirstAdmin(workspaceAdmin("admin"))).isTrue();

        assertThat(admin.getRoles()).extracting(Role::getName).containsExactly("ADMIN", "SUPER_ADMIN");
        assertThat(admin.getStatus()).isEqualTo(User.UserStatus.ACTIVE);
        assertThat(admin.getPasswordHash()).isEqualTo("encoded-hash");
        assertThat(admin.getEmail()).isEqualTo("ana@sitio.example.com");
        assertThat(seeded.getOwner()).isSameAs(admin);
        assertThat(superadmin.getPasswordHash()).isEqualTo(PLACEHOLDER);
        assertThat(service.isPristine()).isFalse();
        assertThat(service.provisionFirstAdmin(workspaceAdmin("admin"))).isFalse();
        verify(userRepository, times(1)).save(any(User.class));
    }

    @Test
    void workspaceAdminWithAnotherUsernameIsCreated() {
        Instance seeded = seededInstance();
        database(List.of(seeded), account("admin", PLACEHOLDER));
        canSaveASuperAdmin();

        assertThat(createService(List.of()).provisionFirstAdmin(workspaceAdmin("ana"))).isTrue();

        User ana = seeded.getOwner();
        assertThat(ana.getUsername()).isEqualTo("ana");
        assertThat(ana.getInstance()).isSameAs(seeded);
        assertThat(ana.getRoles()).extracting(Role::getName).containsExactly("SUPER_ADMIN");
    }

    @Test
    void installationInUseNeverGetsANewSuperAdmin() {
        database(List.of(seededInstance()), account("admin", "hash-propio"), account("superadmin", PLACEHOLDER));
        assertThat(createService(List.of()).provisionFirstAdmin(workspaceAdmin("admin"))).isFalse();
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void weakWorkspacePasswordStopsTheInstallation() throws Exception {
        database(List.of(seededInstance()), account("admin", PLACEHOLDER));
        doThrow(new PasswordPolicyService.PasswordValidationException("débil"))
                .when(passwordPolicyService).validatePassword("StrongPass!2026");
        SetupService service = createService(List.of());
        assertThatThrownBy(() -> service.provisionFirstAdmin(workspaceAdmin("admin")))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("débil");
        verify(userRepository, never()).save(any(User.class));
        assertThat(service.isPristine()).isTrue();
    }

    @Test
    void failedCommitLeavesTheWizardOpenToRetry() {
        Instance seeded = seededInstance();
        database(List.of(seeded), account("admin", PLACEHOLDER));
        when(instanceRepository.save(any(Instance.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(roleRepository.findByNameAndInstanceIdIsNull("SUPER_ADMIN"))
                .thenReturn(Optional.of(Role.builder().name("SUPER_ADMIN").build()));
        doThrow(new TransactionSystemException("commit")).doNothing().when(transactionManager).commit(any());
        SetupForm form = new SetupForm();
        form.setSiteName("Mi sitio");
        form.setDomain("sitio.example.com");
        form.setAdminUsername("ana");
        form.setAdminEmail("ana@sitio.example.com");
        form.useEncodedAdminPassword("hash-del-asistente");
        form.setInstallCms(false);

        SetupService service = createService(List.of());
        assertThatThrownBy(() -> service.executeWizardSetup(form)).isInstanceOf(TransactionSystemException.class);
        assertThat(service.isPristine()).isTrue();
        assertThat(service.executeWizardSetup(form)).isEqualTo(seeded.getId());
        assertThat(service.isPristine()).isFalse();
    }

    @Test
    void headlessCredentialsNeverTouchTheAdminOfAnotherInstance(@TempDir Path root) {
        Instance active = seededInstance();
        User foreign = account("admin", PLACEHOLDER);
        foreign.setInstance(seededInstance());
        when(instanceRepository.findAll()).thenReturn(List.of(active));
        when(userRepository.findAll()).thenReturn(List.of(foreign));
        SetupForm form = new SetupForm();
        form.setAdminUsername("admin");
        form.setAdminPassword("StrongPass!2026");
        createService(List.of(new TestHandler("roles", 10, true, new ArrayList<>())))
                .runPendingInitializers(form, root, Map.of());
        assertThat(foreign.getPasswordHash()).isEqualTo(PLACEHOLDER);
        assertThat(foreign.getStatus()).isEqualTo(User.UserStatus.INACTIVE);
    }

    private record PerSiteHandler(String id, List<String> log) implements SiteInitializerHandler {
        @Override
        public boolean perSite() {
            return true;
        }

        @Override
        public int order() {
            return 50;
        }

        @Override
        public void initialize(InitializerContext ctx) {
            log.add(id + ":" + ctx.siteKey());
        }
    }

    private SetupService createService(List<SiteInitializerHandler> handlers) {
        return new SetupService(
                instanceRepository,
                userRepository,
                roleRepository,
                passwordEncoder,
                passwordPolicyService,
                appRegistry,
                lifecycleManager,
                handlers,
                executionRepository,
                eventPublisher,
                transactionManager
        );
    }

    private record TestHandler(String id, int order, boolean supported, List<String> log) implements SiteInitializerHandler {
        @Override
        public boolean supports(InitializerContext ctx) {
            return supported;
        }

        @Override
        public void initialize(InitializerContext ctx) {
            log.add(id);
        }
    }
}
