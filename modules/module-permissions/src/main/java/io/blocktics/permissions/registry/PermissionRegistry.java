package io.blocktics.permissions.registry;

import io.blocktics.auth.domain.Permission;
import io.blocktics.auth.domain.Role;
import io.blocktics.auth.repository.PermissionRepository;
import io.blocktics.auth.repository.InstanceRepository;
import io.blocktics.auth.repository.RoleRepository;
import io.blocktics.platform.event.DynamicPermissionsChangedEvent;
import io.blocktics.platform.security.DynamicPermissionRegistrar;
import io.blocktics.platform.security.DynamicPermissionSource;
import io.blocktics.platform.security.PermissionNames;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.event.TransactionalEventListener;
import java.util.UUID;
import io.blocktics.platform.app.PlatformApp;
import io.blocktics.platform.security.PermissionContribution;
import io.blocktics.platform.security.PermissionDefinition;
import io.blocktics.platform.security.PermissionScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Sincroniza los permisos que declaran los módulos con la tabla {@code permissions} al arrancar
 * (ADR-0057 §3).
 *
 * <ul>
 *   <li>Fuentes: los beans {@link PermissionContribution} y, por compatibilidad, los nombres de
 *       {@link PlatformApp#permissions()} que ninguna contribución declara.</li>
 *   <li>Crea los que faltan y actualiza etiqueta, grupo, descripción y alcance.</li>
 *   <li>Nunca borra: un permiso {@code declared} que ya nadie declara queda obsoleto.</li>
 *   <li>Los permisos {@code legacy} y {@code dynamic} no se tocan, salvo que un módulo los declare.</li>
 * </ul>
 */
@Component
public class PermissionRegistry implements DynamicPermissionRegistrar {

    private static final Logger log = LoggerFactory.getLogger(PermissionRegistry.class);

    private final PermissionRepository permissionRepository;
    private final RoleRepository roleRepository;
    private final ObjectProvider<PermissionContribution> contributions;
    private final ObjectProvider<PlatformApp> apps;
    private final Map<String, CopyOnWriteArrayList<PermissionContribution>> pluginContributions = new ConcurrentHashMap<>();
    private ObjectProvider<DynamicPermissionSource> dynamicSources;
    private InstanceRepository instanceRepository;

    public PermissionRegistry(PermissionRepository permissionRepository,
                              RoleRepository roleRepository,
                              ObjectProvider<PermissionContribution> contributions,
                              ObjectProvider<PlatformApp> apps) {
        this.permissionRepository = permissionRepository;
        this.roleRepository = roleRepository;
        this.contributions = contributions;
        this.apps = apps;
    }

    @Autowired(required = false)
    void setDynamicSources(ObjectProvider<DynamicPermissionSource> dynamicSources,
                           InstanceRepository instanceRepository) {
        this.dynamicSources = dynamicSources;
        this.instanceRepository = instanceRepository;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void onApplicationReady() {
        SyncResult result = sync(collectDefinitions());
        int granted = grantToAdministrators(result.active());
        declaredSynced = true;
        log.info("Registro de permisos: {} declarados, {} creados, {} actualizados, {} obsoletos, {} asignados a administradores",
            result.declared(), result.created(), result.updated(), result.deprecated(), granted);
        if (instanceRepository != null) {
            int dynamic = 0;
            for (var instance : instanceRepository.findAll()) {
                dynamic += syncDynamic(instance.getId()).declared();
            }
            log.info("Registro de permisos: {} permisos dinámicos (objetos, flujos, tableros)", dynamic);
        }
    }

    /** Ya se sincronizaron los permisos declarados en este arranque. */
    private volatile boolean declaredSynced;

    /**
     * Permisos declarados por los módulos, sincronizados dentro de la transacción actual. Al arrancar, el
     * initializer corre antes que {@link #onApplicationReady()}; {@code roles.json} lo llama para que en una
     * instalación nueva existan los permisos de plataforma que nombra. Después del arranque no hace nada.
     */
    void syncDeclared() {
        if (declaredSynced) return;
        SyncResult result = sync(collectDefinitions());
        grantToAdministrators(result.active());
    }

    /** Un módulo creó, cambió o borró un recurso con permisos: se relee su instancia (ADR-0057 §4). */
    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onDynamicPermissionsChanged(DynamicPermissionsChangedEvent event) {
        if (event.tenantId() == null) return;
        SyncResult r = syncDynamic(event.tenantId());
        if (r.created() + r.updated() + r.deprecated() > 0) {
            log.info("Permisos dinámicos de la instancia {}: {} creados, {} actualizados, {} obsoletos",
                event.tenantId(), r.created(), r.updated(), r.deprecated());
        }
    }

    @Override
    @Transactional
    public void registerContribution(String ownerId, PermissionContribution contribution) {
        if (ownerId == null || ownerId.isBlank() || contribution == null) {
            return;
        }
        pluginContributions.computeIfAbsent(ownerId.trim(), k -> new CopyOnWriteArrayList<>()).add(contribution);
        if (declaredSynced) {
            SyncResult result = sync(collectDefinitions());
            int granted = grantToAdministrators(result.active());
            log.info("Permisos sincronizados en caliente para módulo '{}': {} creados, {} actualizados, {} asignados",
                ownerId, result.created(), result.updated(), granted);
        }
    }

    @Override
    public void unregisterByOwner(String ownerId) {
        if (ownerId == null || ownerId.isBlank()) {
            return;
        }
        CopyOnWriteArrayList<PermissionContribution> removed = pluginContributions.remove(ownerId.trim());
        if (removed != null && !removed.isEmpty()) {
            log.info("Contribuciones de permisos en memoria desasociadas para módulo '{}'", ownerId);
        }
    }

    /**
     * Antes de ADR-0057 la API de objetos dejaba leer a cualquier usuario con sesión y escribir a EDITOR.
     * Para no quitar ese acceso de golpe, al nacer el permiso de un objeto se da a los roles globales
     * EDITOR (ver, crear, editar) y VIEWER (ver). Solo al crearlo: si luego se quita, no vuelve.
     */
    private void grantLegacyDefaults(List<Permission> fresh) {
        if (fresh.isEmpty()) return;
        Map<String, Set<String>> byRole = Map.of(
            Role.PredefinedRoles.EDITOR.name(), Set.of("read", "create", "update"),
            Role.PredefinedRoles.VIEWER.name(), Set.of("read"));
        byRole.forEach((roleName, actions) -> roleRepository.findByNameAndInstanceIdIsNull(roleName).ifPresent(role -> {
            List<Permission> current = new java.util.ArrayList<>(role.getPermissions());
            boolean changed = false;
            for (Permission p : fresh) {
                String name = p.getName();
                if (!name.startsWith("objects:") || name.startsWith("objects:definitions:")) continue;
                String action = name.substring(name.lastIndexOf(':') + 1);
                if (actions.contains(action) && !current.contains(p)) {
                    current.add(p);
                    changed = true;
                }
            }
            if (changed) {
                role.setPermissions(current);
                roleRepository.save(role);
            }
        }));
    }

    /** Sincroniza los permisos dinámicos de una instancia con lo que hoy declaran las fuentes. */
    SyncResult syncDynamic(UUID instanceId) {
        Map<String, PermissionDefinition> defs = new LinkedHashMap<>();
        if (dynamicSources != null) {
            dynamicSources.orderedStream().forEach(source -> {
                try {
                    List<PermissionDefinition> list = source.permissionsFor(instanceId);
                    if (list != null) list.forEach(d -> defs.merge(d.name(), d, PermissionRegistry::mergeScopes));
                } catch (RuntimeException e) {
                    log.error("{} no pudo dar sus permisos dinámicos: {}", source.getClass().getName(), e.getMessage());
                }
            });
        }
        Map<String, Permission> existing = permissionRepository.findByInstanceId(instanceId).stream()
            .collect(Collectors.toMap(Permission::getName, Function.identity(), (a, b) -> a));
        int created = 0, updated = 0, deprecated = 0;
        List<Permission> active = new java.util.ArrayList<>();
        List<Permission> fresh = new java.util.ArrayList<>();
        for (PermissionDefinition def : defs.values()) {
            Permission p = existing.get(def.name());
            boolean isNew = p == null;
            if (isNew) {
                p = new Permission();
                p.setName(def.name());
                p.setResource(def.module());
                p.setAction(def.name().substring(def.name().indexOf(':') + 1));
                p.setInstanceId(instanceId);
            }
            boolean changed = apply(p, def, Permission.ORIGIN_DYNAMIC);
            if (isNew || changed) {
                p = permissionRepository.save(p);
                if (isNew) created++; else updated++;
                if (isNew) fresh.add(p);
            }
            active.add(p);
        }
        grantLegacyDefaults(fresh);
        for (Permission p : existing.values()) {
            if (!p.isDeprecated() && !defs.containsKey(p.getName())) {
                p.setDeprecated(true);
                permissionRepository.save(p);
                deprecated++;
            }
        }
        return new SyncResult(defs.size(), created, updated, deprecated, active);
    }

    /** Une las definiciones de todas las fuentes; si dos declaran el mismo nombre, se suman sus alcances. */
    Map<String, PermissionDefinition> collectDefinitions() {
        Map<String, PermissionDefinition> byName = new LinkedHashMap<>();
        contributions.orderedStream().forEach(contribution -> {
            List<PermissionDefinition> declared;
            try {
                declared = contribution.permissions();
            } catch (RuntimeException e) {
                log.error("{} no pudo declarar sus permisos: {}", contribution.getClass().getName(), e.getMessage());
                return;
            }
            if (declared == null) return;
            for (PermissionDefinition def : declared) {
                byName.merge(def.name(), def, PermissionRegistry::mergeScopes);
            }
        });
        for (CopyOnWriteArrayList<PermissionContribution> list : pluginContributions.values()) {
            for (PermissionContribution contribution : list) {
                List<PermissionDefinition> declared;
                try {
                    declared = contribution.permissions();
                } catch (RuntimeException e) {
                    log.error("{} no pudo declarar sus permisos dinámicos: {}", contribution.getClass().getName(), e.getMessage());
                    continue;
                }
                if (declared == null) continue;
                for (PermissionDefinition def : declared) {
                    byName.merge(def.name(), def, PermissionRegistry::mergeScopes);
                }
            }
        }
        apps.orderedStream().forEach(app -> {
            if (app.permissions() == null) return;
            String group = app.descriptor() != null && app.descriptor().displayName() != null
                ? app.descriptor().displayName() : app.getClass().getSimpleName();
            for (var legacy : app.permissions()) {
                if (legacy == null || legacy.name() == null) continue;
                try {
                    PermissionDefinition def = PermissionDefinition.instance(legacy.name(), group, legacy.name(), null);
                    byName.putIfAbsent(def.name(), def);
                } catch (IllegalArgumentException e) {
                    log.warn("Permiso ignorado de la app {}: {}", group, e.getMessage());
                }
            }
        });
        return byName;
    }

    private static PermissionDefinition mergeScopes(PermissionDefinition first, PermissionDefinition second) {
        if (first.scopes().equals(second.scopes())) return first;
        Set<PermissionScope> scopes = EnumSet.copyOf(first.scopes());
        scopes.addAll(second.scopes());
        log.warn("El permiso {} se declara más de una vez con alcances distintos; se usan ambos", first.name());
        return new PermissionDefinition(first.name(), first.group(), first.label(), first.description(), scopes);
    }

    SyncResult sync(Map<String, PermissionDefinition> definitions) {
        Map<String, Permission> existing = permissionRepository.findAllGlobal().stream()
            .collect(Collectors.toMap(Permission::getName, Function.identity(), (a, b) -> a));
        int created = 0, updated = 0, deprecated = 0;
        List<Permission> active = new java.util.ArrayList<>();

        for (PermissionDefinition def : definitions.values()) {
            Permission p = existing.get(def.name());
            boolean isNew = p == null;
            if (isNew) {
                p = new Permission();
                p.setName(def.name());
                p.setResource(def.module());
                p.setAction(def.name().substring(def.name().indexOf(':') + 1));
            }
            boolean changed = apply(p, def, Permission.ORIGIN_DECLARED);
            if (isNew || changed) {
                p = permissionRepository.save(p);
                if (isNew) created++; else updated++;
            }
            active.add(p);
        }

        for (Permission p : existing.values()) {
            if (Permission.ORIGIN_DECLARED.equals(p.getOrigin()) && !p.isDeprecated()
                    && !definitions.containsKey(p.getName())) {
                p.setDeprecated(true);
                permissionRepository.save(p);
                deprecated++;
            }
        }
        return new SyncResult(definitions.size(), created, updated, deprecated, active);
    }

    /** Copia la definición al permiso; devuelve true si cambió algo. */
    private static boolean apply(Permission p, PermissionDefinition def, String origin) {
        String scopes = def.scopes().stream().map(Enum::name)
            .collect(Collectors.toCollection(TreeSet::new)).stream().collect(Collectors.joining(","));
        // Una fila heredada del SQL trae una descripción que repite la etiqueta: se reemplaza.
        String description = def.description() != null ? def.description()
            : Permission.ORIGIN_LEGACY.equals(p.getOrigin()) ? null : p.getDescription();
        boolean changed = !eq(p.getModule(), def.module())
            || !eq(p.getLabel(), def.label())
            || !eq(p.getGroupName(), def.group())
            || !eq(p.getDescription(), description)
            || !eq(p.getScopes(), scopes)
            || !origin.equals(p.getOrigin())
            || p.isDeprecated();
        p.setModule(def.module());
        p.setLabel(def.label());
        p.setGroupName(def.group());
        p.setDescription(description);
        p.setScopes(scopes);
        p.setOrigin(origin);
        p.setDeprecated(false);
        return changed;
    }

    private static boolean eq(Object a, Object b) {
        return a == null ? b == null : a.equals(b);
    }

    /**
     * SUPER_ADMIN y ADMIN pueden todo (ADR-0057 §5), así que sus roles reciben cada permiso declarado,
     * salvo que ADMIN no recibe los reservados a SUPER_ADMIN ({@link PermissionNames#SUPER_ADMIN_ONLY}).
     * Sin esto, un ADMIN no podría dar permisos nuevos a otros roles: el gestor solo deja conceder los
     * que el actor tiene.
     */
    int grantToAdministrators(List<Permission> declared) {
        int granted = 0;
        for (String name : List.of(Role.PredefinedRoles.SUPER_ADMIN.name(), Role.PredefinedRoles.ADMIN.name())) {
            Role role = roleRepository.findByNameAndInstanceIdIsNull(name).orElse(null);
            if (role == null) continue;
            boolean isAdmin = Role.PredefinedRoles.ADMIN.name().equals(name);
            List<Permission> current = new java.util.ArrayList<>(role.getPermissions());
            boolean changed = false;
            // ADMIN no tiene los permisos reservados a SUPER_ADMIN (ni los recibe ni los conserva)
            if (isAdmin && current.removeIf(p -> PermissionNames.SUPER_ADMIN_ONLY.contains(p.getName()))) {
                changed = true;
            }
            for (Permission p : declared) {
                if (p.getInstanceId() != null || current.contains(p)) continue;
                if (isAdmin && PermissionNames.SUPER_ADMIN_ONLY.contains(p.getName())) continue;
                current.add(p);
                granted++;
                changed = true;
            }
            if (changed) {
                role.setPermissions(current);
                roleRepository.save(role);
            }
        }
        return granted;
    }

    record SyncResult(int declared, int created, int updated, int deprecated, List<Permission> active) {}
}
