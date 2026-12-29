package io.blocktics.permissions.registry;

import io.blocktics.auth.domain.Permission;
import io.blocktics.auth.domain.Role;
import io.blocktics.auth.repository.PermissionRepository;
import io.blocktics.auth.repository.RoleRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.event.AccessChangedEvent;
import io.blocktics.platform.event.PluginsLoadedEvent;
import io.blocktics.platform.security.PermissionNames;
import io.blocktics.platform.security.RoleProvisioningAPI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.regex.Pattern;

/** {@link RoleProvisioningAPI}: roles de negocio desde {@code roles.json} (ADR-0057 §8). */
@Service
public class RoleProvisioningService implements RoleProvisioningAPI {

    private static final Logger log = LoggerFactory.getLogger(RoleProvisioningService.class);
    private static final Pattern NAME = Pattern.compile("^[A-Z][A-Z0-9_]{1,49}$");
    static final int DEFAULT_LEVEL = 30;
    /** Por debajo de ADMIN (80) y de los roles de gestión. */
    static final int MAX_LEVEL = 70;

    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final PermissionRegistry registry;
    private final PlatformAPI platformAPI;

    /** Roles con permisos que aún no existían antes de cargar los plugins: puede aportarlos uno de ellos. */
    private final ConcurrentLinkedQueue<AwaitingRole> awaitingPlugins = new ConcurrentLinkedQueue<>();
    private volatile boolean pluginsLoaded;

    private record AwaitingRole(UUID instanceId, RoleSpec spec) {}

    public RoleProvisioningService(RoleRepository roleRepository,
                                   PermissionRepository permissionRepository,
                                   PermissionRegistry registry,
                                   PlatformAPI platformAPI) {
        this.roleRepository = roleRepository;
        this.permissionRepository = permissionRepository;
        this.registry = registry;
        this.platformAPI = platformAPI;
    }

    @Override
    @Transactional
    public Result ensureRole(UUID instanceId, RoleSpec spec) {
        if (instanceId == null || spec == null) throw new IllegalArgumentException("roles.json: rol sin instancia");
        String name = Role.canonicalName(spec.name() == null ? "" : spec.name().trim().toUpperCase(Locale.ROOT));
        if (name == null || !NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("roles.json: nombre de rol inválido '" + spec.name() + "' (MAYÚSCULAS_Y_GUIONES_BAJOS)");
        }
        for (Role.PredefinedRoles r : Role.PredefinedRoles.values()) {
            if (r.name().equals(name)) throw new IllegalArgumentException("roles.json: '" + name + "' es un rol del sistema");
        }
        boolean site = "site".equalsIgnoreCase(spec.scope());

        // En una instalación nueva el initializer corre antes que el registro: aún no existen los permisos de
        // plataforma (cms:*, user:*…) ni los de objetos, flujos y tableros recién creados en esta misma ejecución.
        // Se sincronizan aquí, dentro de la transacción.
        registry.syncDeclared();
        registry.syncDynamic(instanceId);

        List<Permission> visible = permissionRepository.findVisible(instanceId);
        Set<Permission> wanted = new LinkedHashSet<>();
        List<String> skipped = new ArrayList<>();
        for (String raw : spec.permissions() == null ? List.<String>of() : spec.permissions()) {
            String pattern = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
            List<Permission> matches = pattern.endsWith(":*")
                ? visible.stream().filter(p -> p.getName().startsWith(pattern.substring(0, pattern.length() - 1))).toList()
                : visible.stream().filter(p -> p.getName().equals(pattern)).toList();
            List<Permission> allowed = matches.stream()
                .filter(p -> !p.isDeprecated())
                .filter(p -> !PermissionNames.SUPER_ADMIN_ONLY.contains(p.getName()))
                .filter(p -> !site || p.isGrantableBySite())
                .toList();
            if (allowed.isEmpty()) skipped.add(raw);
            wanted.addAll(allowed);
        }

        Role role = roleRepository.findVisibleByName(name, instanceId).orElse(null);
        if (role != null && role.getInstanceId() == null) {
            throw new IllegalArgumentException("roles.json: '" + name + "' ya es un rol global del sistema");
        }
        boolean created = role == null;
        if (created) {
            role = new Role();
            role.setName(name);
            role.setInstanceId(instanceId);
            role.setScope(site ? Role.RoleScope.SITE : Role.RoleScope.GLOBAL);
            int level = spec.level() == null ? DEFAULT_LEVEL : Math.max(1, Math.min(MAX_LEVEL, spec.level()));
            role.setLevel(level);
            role.setPermissions(new ArrayList<>());
        } else if (role.isSiteRole() != site) {
            throw new IllegalArgumentException("roles.json: el rol '" + name + "' ya existe con otro alcance");
        }
        String label = spec.label() != null && !spec.label().isBlank() ? spec.label().trim() : name;
        if (created || role.getDescription() == null || role.getDescription().isBlank()) role.setDescription(label);

        List<Permission> current = new ArrayList<>(role.getPermissions() != null ? role.getPermissions() : List.of());
        int added = 0;
        for (Permission p : wanted) {
            if (current.stream().noneMatch(c -> c.getId() != null && c.getId().equals(p.getId()))) {
                current.add(p);
                added++;
            }
        }
        if (created || added > 0) {
            role.setPermissions(current);
            roleRepository.save(role);
            platformAPI.publishEvent(new AccessChangedEvent(instanceId, null));
        }
        if (!skipped.isEmpty() && !pluginsLoaded) {
            awaitingPlugins.add(new AwaitingRole(instanceId,
                new RoleSpec(name, spec.label(), spec.scope(), spec.level(), List.copyOf(skipped))));
            log.info("roles.json: rol {} — permisos que esperan a que carguen los plugins: {}", name, skipped);
        } else if (!skipped.isEmpty()) {
            log.warn("roles.json: rol {} — permisos que no existen o no se pueden dar a este rol: {}", name, skipped);
        }
        return new Result(created, added, List.copyOf(skipped));
    }

    /**
     * En una instalación nueva {@code roles.json} se aplica antes de cargar los módulos de disco, que son los que
     * registran sus permisos. Aquí se agregan los que faltaban, con las mismas reglas de {@link #ensureRole}.
     */
    @EventListener(PluginsLoadedEvent.class)
    @Order(20)
    @Transactional
    public void grantPermissionsFromPlugins() {
        pluginsLoaded = true;
        AwaitingRole pending;
        while ((pending = awaitingPlugins.poll()) != null) {
            RoleSpec spec = pending.spec();
            if (roleRepository.findVisibleByName(spec.name(), pending.instanceId()).isEmpty()) continue;
            Result result = ensureRole(pending.instanceId(), spec);
            log.info("roles.json: rol {} — {} permisos agregados al cargar los plugins", spec.name(), result.permissionsAdded());
        }
    }
}
