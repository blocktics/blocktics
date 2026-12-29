package io.blocktics.permissions.registry;

import io.blocktics.auth.domain.Permission;
import io.blocktics.auth.domain.Role;
import io.blocktics.auth.repository.PermissionRepository;
import io.blocktics.auth.repository.RoleRepository;
import io.blocktics.platform.app.AppDescriptor;
import io.blocktics.platform.app.PlatformApp;
import io.blocktics.platform.security.PermissionContribution;
import io.blocktics.platform.security.PermissionDefinition;
import io.blocktics.platform.security.PermissionScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PermissionRegistryTest {

    @Mock private PermissionRepository permissionRepository;
    @Mock private RoleRepository roleRepository;
    @Mock private ObjectProvider<PermissionContribution> contributions;
    @Mock private ObjectProvider<PlatformApp> apps;

    private PermissionRegistry registry;
    private final List<Permission> stored = new ArrayList<>();

    @BeforeEach
    void setUp() {
        registry = new PermissionRegistry(permissionRepository, roleRepository, contributions, apps);
        lenient().when(permissionRepository.findAllGlobal()).thenAnswer(inv -> List.copyOf(stored));
        lenient().when(permissionRepository.save(any(Permission.class))).thenAnswer(inv -> {
            Permission p = inv.getArgument(0);
            if (p.getId() == null) p.setId(java.util.UUID.randomUUID());
            return p;
        });
        lenient().when(apps.orderedStream()).thenAnswer(inv -> Stream.empty());
    }

    private void contribute(PermissionDefinition... defs) {
        PermissionContribution c = () -> List.of(defs);
        when(contributions.orderedStream()).thenAnswer(inv -> Stream.of(c));
    }

    private Permission storedPermission(String name, String origin) {
        Permission p = new Permission();
        p.setName(name);
        p.setResource(name.substring(0, name.indexOf(':')));
        p.setAction(name.substring(name.indexOf(':') + 1));
        p.setOrigin(origin);
        stored.add(p);
        return p;
    }

    @Test
    void syncDeclaredCreatesPlatformPermissionsBeforeStartupAndThenDoesNothing() {
        // roles.json en una instalación nueva: el initializer corre antes que onApplicationReady
        contribute(PermissionDefinition.site("cms:pages:read", "Sitios", "Ver páginas", null));
        registry.syncDeclared();
        verify(permissionRepository).save(any(Permission.class));

        registry.onApplicationReady();
        org.mockito.Mockito.clearInvocations(permissionRepository, contributions);
        registry.syncDeclared();
        verify(contributions, org.mockito.Mockito.never()).orderedStream();
    }

    @Test
    void createsMissingPermissionsWithLabelsAndScopes() {
        contribute(PermissionDefinition.site("cms:pages:write", "Sitios", "Editar páginas", null));

        var result = registry.sync(registry.collectDefinitions());

        ArgumentCaptor<Permission> saved = ArgumentCaptor.forClass(Permission.class);
        verify(permissionRepository).save(saved.capture());
        Permission p = saved.getValue();
        assertThat(p.getName()).isEqualTo("cms:pages:write");
        assertThat(p.getModule()).isEqualTo("cms");
        assertThat(p.getResource()).isEqualTo("cms");
        assertThat(p.getAction()).isEqualTo("pages:write");
        assertThat(p.getLabel()).isEqualTo("Editar páginas");
        assertThat(p.getGroupName()).isEqualTo("Sitios");
        assertThat(p.getScopes()).isEqualTo("INSTANCE,SITE");
        assertThat(p.isGrantableBySite()).isTrue();
        assertThat(p.getOrigin()).isEqualTo(Permission.ORIGIN_DECLARED);
        assertThat(result.created()).isEqualTo(1);
    }

    @Test
    void adoptsLegacyRowAndDropsItsRepeatedDescription() {
        Permission legacy = storedPermission("cms:pages:read", Permission.ORIGIN_LEGACY);
        legacy.setDescription("Ver páginas CMS");
        contribute(PermissionDefinition.instance("cms:pages:read", "Sitios", "Ver páginas", null));

        var result = registry.sync(registry.collectDefinitions());

        assertThat(result.updated()).isEqualTo(1);
        assertThat(legacy.getOrigin()).isEqualTo(Permission.ORIGIN_DECLARED);
        assertThat(legacy.getLabel()).isEqualTo("Ver páginas");
        assertThat(legacy.getDescription()).isNull();
    }

    @Test
    void doesNotSaveWhenNothingChanged() {
        Permission current = storedPermission("cms:pages:read", Permission.ORIGIN_DECLARED);
        current.setModule("cms");
        current.setLabel("Ver páginas");
        current.setGroupName("Sitios");
        current.setScopes("INSTANCE");
        contribute(PermissionDefinition.instance("cms:pages:read", "Sitios", "Ver páginas", null));

        var result = registry.sync(registry.collectDefinitions());

        assertThat(result.created()).isZero();
        assertThat(result.updated()).isZero();
        verify(permissionRepository, never()).save(any());
    }

    @Test
    void deprecatesDeclaredPermissionsNobodyDeclaresAnymore() {
        Permission gone = storedPermission("cms:old:thing", Permission.ORIGIN_DECLARED);
        Permission legacy = storedPermission("content:read", Permission.ORIGIN_LEGACY);
        contribute();

        var result = registry.sync(registry.collectDefinitions());

        assertThat(gone.isDeprecated()).isTrue();
        assertThat(legacy.isDeprecated()).isFalse();
        assertThat(result.deprecated()).isEqualTo(1);
        verify(permissionRepository, never()).delete(any());
    }

    @Test
    void redeclaringRestoresADeprecatedPermission() {
        Permission p = storedPermission("cms:pages:read", Permission.ORIGIN_DECLARED);
        p.setDeprecated(true);
        contribute(PermissionDefinition.instance("cms:pages:read", "Sitios", "Ver páginas", null));

        registry.sync(registry.collectDefinitions());

        assertThat(p.isDeprecated()).isFalse();
    }

    @Test
    void mergesScopesWhenTwoModulesDeclareTheSameName() {
        PermissionContribution a = () -> List.of(PermissionDefinition.instance("x:y:read", "G", "L", null));
        PermissionContribution b = () -> List.of(PermissionDefinition.site("x:y:read", "G", "L", null));
        when(contributions.orderedStream()).thenAnswer(inv -> Stream.of(a, b));

        Map<String, PermissionDefinition> defs = registry.collectDefinitions();

        assertThat(defs.get("x:y:read").scopes()).contains(PermissionScope.SITE, PermissionScope.INSTANCE);
    }

    @Test
    void appPermissionsWithoutContributionAreRegisteredWithTheAppName() {
        contribute(PermissionDefinition.instance("cms:pages:read", "Sitios", "Ver páginas", null));
        PlatformApp app = mock(PlatformApp.class);
        when(app.descriptor()).thenReturn(AppDescriptor.of("catalog", "1.0.0", "Catálogo"));
        when(app.permissions()).thenReturn(List.of(
            io.blocktics.platform.app.Permission.of("catalog:products:write"),
            io.blocktics.platform.app.Permission.of("cms:pages:read"),
            io.blocktics.platform.app.Permission.of("not valid")));
        when(apps.orderedStream()).thenAnswer(inv -> Stream.of(app));

        Map<String, PermissionDefinition> defs = registry.collectDefinitions();

        assertThat(defs).containsKeys("catalog:products:write", "cms:pages:read").hasSize(2);
        assertThat(defs.get("catalog:products:write").group()).isEqualTo("Catálogo");
        assertThat(defs.get("cms:pages:read").label()).isEqualTo("Ver páginas");
    }

    @Test
    void administratorsReceiveEveryDeclaredPermission() {
        Permission owned = storedPermission("cms:pages:read", Permission.ORIGIN_DECLARED);
        Permission fresh = storedPermission("cms:templates:read", Permission.ORIGIN_DECLARED);
        Role admin = new Role();
        admin.setName("ADMIN");
        admin.setPermissions(List.of(owned));
        when(roleRepository.findByNameAndInstanceIdIsNull("ADMIN")).thenReturn(java.util.Optional.of(admin));
        when(roleRepository.findByNameAndInstanceIdIsNull("SUPER_ADMIN")).thenReturn(java.util.Optional.empty());
        owned.setId(java.util.UUID.randomUUID());
        fresh.setId(java.util.UUID.randomUUID());

        int granted = registry.grantToAdministrators(List.of(owned, fresh));

        assertThat(granted).isEqualTo(1);
        assertThat(admin.getPermissions()).containsExactlyInAnyOrder(owned, fresh);
        verify(roleRepository).save(admin);
    }

    @Test
    void adminNeverKeepsSuperAdminOnlyPermissions() {
        Permission system = storedPermission("system:admin", Permission.ORIGIN_DECLARED);
        Permission pages = storedPermission("cms:pages:read", Permission.ORIGIN_DECLARED);
        system.setId(java.util.UUID.randomUUID());
        pages.setId(java.util.UUID.randomUUID());
        Role admin = new Role();
        admin.setName("ADMIN");
        admin.setPermissions(List.of(system));
        Role superAdmin = new Role();
        superAdmin.setName("SUPER_ADMIN");
        superAdmin.setPermissions(List.of());
        when(roleRepository.findByNameAndInstanceIdIsNull("ADMIN")).thenReturn(java.util.Optional.of(admin));
        when(roleRepository.findByNameAndInstanceIdIsNull("SUPER_ADMIN")).thenReturn(java.util.Optional.of(superAdmin));

        registry.grantToAdministrators(List.of(system, pages));

        assertThat(admin.getPermissions()).containsExactly(pages);
        assertThat(superAdmin.getPermissions()).containsExactlyInAnyOrder(system, pages);
    }

    @Test
    void dynamicPermissionsAreSyncedPerInstanceAndDeprecatedWhenGone() {
        java.util.UUID instance = java.util.UUID.randomUUID();
        Permission gone = new Permission();
        gone.setName("objects:viejo:read");
        gone.setInstanceId(instance);
        gone.setOrigin(Permission.ORIGIN_DYNAMIC);
        when(permissionRepository.findByInstanceId(instance)).thenReturn(List.of(gone));
        ObjectProvider<io.blocktics.platform.security.DynamicPermissionSource> sources = mock(ObjectProvider.class);
        io.blocktics.platform.security.DynamicPermissionSource source = id -> List.of(
            PermissionDefinition.site("objects:pedido:read", "Pedidos", "Ver pedidos", null));
        when(sources.orderedStream()).thenAnswer(inv -> Stream.of(source));
        lenient().when(roleRepository.findByNameAndInstanceIdIsNull(any())).thenReturn(java.util.Optional.empty());
        registry.setDynamicSources(sources, mock(io.blocktics.auth.repository.InstanceRepository.class));

        PermissionRegistry.SyncResult result = registry.syncDynamic(instance);

        assertThat(result.created()).isEqualTo(1);
        assertThat(result.deprecated()).isEqualTo(1);
        assertThat(gone.isDeprecated()).isTrue();
        Permission created = result.active().get(0);
        assertThat(created.getInstanceId()).isEqualTo(instance);
        assertThat(created.getOrigin()).isEqualTo(Permission.ORIGIN_DYNAMIC);
        assertThat(created.isGrantableBySite()).isTrue();
    }

    @Test
    void newObjectPermissionsKeepTheAccessEditorsAndViewersHadBefore() {
        java.util.UUID instance = java.util.UUID.randomUUID();
        when(permissionRepository.findByInstanceId(instance)).thenReturn(List.of());
        ObjectProvider<io.blocktics.platform.security.DynamicPermissionSource> sources = mock(ObjectProvider.class);
        io.blocktics.platform.security.DynamicPermissionSource source = id -> List.of(
            PermissionDefinition.site("objects:pedido:read", "Pedidos", "Ver", null),
            PermissionDefinition.site("objects:pedido:update", "Pedidos", "Editar", null),
            PermissionDefinition.site("objects:pedido:delete", "Pedidos", "Eliminar", null));
        when(sources.orderedStream()).thenAnswer(inv -> Stream.of(source));
        Role editor = new Role();
        editor.setName("EDITOR");
        editor.setPermissions(List.of());
        Role viewer = new Role();
        viewer.setName("VIEWER");
        viewer.setPermissions(List.of());
        when(roleRepository.findByNameAndInstanceIdIsNull("EDITOR")).thenReturn(java.util.Optional.of(editor));
        when(roleRepository.findByNameAndInstanceIdIsNull("VIEWER")).thenReturn(java.util.Optional.of(viewer));
        registry.setDynamicSources(sources, mock(io.blocktics.auth.repository.InstanceRepository.class));

        registry.syncDynamic(instance);

        assertThat(editor.getPermissions()).extracting(Permission::getName)
            .containsExactlyInAnyOrder("objects:pedido:read", "objects:pedido:update");
        assertThat(viewer.getPermissions()).extracting(Permission::getName).containsExactly("objects:pedido:read");
    }

    @Test
    void aFailingContributionDoesNotStopTheOthers() {
        PermissionContribution broken = () -> { throw new IllegalStateException("boom"); };
        PermissionContribution ok = () -> List.of(PermissionDefinition.instance("a:b:c", "G", "L", null));
        when(contributions.orderedStream()).thenAnswer(inv -> Stream.of(broken, ok));

        assertThat(registry.collectDefinitions()).containsOnlyKeys("a:b:c");
    }
}
