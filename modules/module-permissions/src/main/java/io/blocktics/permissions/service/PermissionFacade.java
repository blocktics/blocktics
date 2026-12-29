package io.blocktics.permissions.service;

import io.blocktics.auth.domain.Permission;
import io.blocktics.auth.domain.Role;
import io.blocktics.auth.repository.PermissionRepository;
import io.blocktics.auth.repository.RoleRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.event.AccessChangedEvent;
import io.blocktics.platform.security.PermissionNames;
import io.blocktics.platform.api.UserContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
@Transactional
public class PermissionFacade {

    /** Nivel por defecto de un rol personalizado (por debajo de VIEWER=20, igual que GUEST). */
    public static final int DEFAULT_CUSTOM_LEVEL = 10;
    /** Un rol personalizado nunca puede igualar ni superar a SUPER_ADMIN. */
    public static final int MAX_CUSTOM_LEVEL = Role.PredefinedRoles.SUPER_ADMIN.getLevel() - 1;
    public static final int MAX_DESCRIPTION_LENGTH = 255;

    private static final Pattern NAME_PATTERN = Pattern.compile("^[A-Z][A-Z0-9_]{1,49}$");

    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final PlatformAPI platformAPI;

    public PermissionFacade(RoleRepository roleRepository, PermissionRepository permissionRepository,
                            PlatformAPI platformAPI) {
        this.roleRepository = roleRepository;
        this.permissionRepository = permissionRepository;
        this.platformAPI = platformAPI;
    }

    /**
     * Reglas de acceso del usuario actual, calculadas desde sus roles en BD
     * (nivel máximo y unión de permisos).
     */
    @Transactional(readOnly = true)
    public RoleAccess currentAccess() {
        UserContext user;
        try {
            user = platformAPI.currentUser();
        } catch (RuntimeException e) {
            user = null;
        }
        if (user == null || user.roles() == null) {
            return new RoleAccess(false, 0, Set.of());
        }
        boolean superAdmin = user.roles().stream().anyMatch(Role::isSuperAdminName);
        int level = 0;
        Set<UUID> ownPermissions = new HashSet<>();
        for (String authority : user.roles()) {
            // PlatformAPI entrega nombres de rol tal cual en BD ("ADMIN"); se aceptan también con "ROLE_".
            if (authority == null || authority.startsWith("INSTANCE_")) continue;
            Optional<Role> role = roleRepository.findVisibleByName(Role.canonicalName(authority), user.instanceId());
            if (role.isEmpty()) continue;
            if (role.get().getLevel() != null) level = Math.max(level, role.get().getLevel());
            role.get().getPermissions().forEach(p -> ownPermissions.add(p.getId()));
        }
        // ADR-0057: ADMIN puede todo en su instancia, así que puede dar cualquier permiso visible en ella
        // (incluidos los dinámicos de objetos, flujos y tableros), salvo los reservados a SUPER_ADMIN.
        boolean admin = user.roles().stream()
            .anyMatch(r -> Role.PredefinedRoles.ADMIN.name().equals(Role.canonicalName(r)));
        if (admin && !superAdmin && user.instanceId() != null) {
            permissionRepository.findVisible(user.instanceId()).stream()
                .filter(p -> !PermissionNames.SUPER_ADMIN_ONLY.contains(p.getName()))
                .forEach(p -> ownPermissions.add(p.getId()));
        }
        return new RoleAccess(superAdmin, level, ownPermissions);
    }

    /** Permisos que el usuario actual puede otorgar (todos para SUPER_ADMIN). */
    @Transactional(readOnly = true)
    public List<Permission> findGrantablePermissions() {
        RoleAccess access = currentAccess();
        UUID instanceId = currentInstanceId();
        // ADR-0057: los obsoletos ya no se ofrecen; los dinámicos solo en su instancia
        return permissionRepository.findVisible(instanceId).stream()
            .filter(p -> !p.isDeprecated())
            .filter(access::canGrant)
            .toList();
    }

    /** Roles visibles en la instancia actual: globales (sistema) y propios de la instancia. */
    @Transactional(readOnly = true)
    public List<Role> findAllRoles() {
        return roleRepository.findVisibleWithPermissions(currentInstanceId());
    }

    /** Roles visibles en la instancia actual filtrados por ámbito (GLOBAL o SITE). */
    @Transactional(readOnly = true)
    public List<Role> findRolesByScope(Role.RoleScope scope) {
        Role.RoleScope resolved = scope != null ? scope : Role.RoleScope.GLOBAL;
        return roleRepository.findVisibleByScopeWithPermissions(currentInstanceId(), resolved);
    }

    /**
     * Agrupa una lista de permisos por su recurso ({@code permission.resource}) usando etiquetas legibles
     * y orden alfabético por nombre de permiso.
     */
    public Map<String, List<Permission>> groupPermissionsByResource(List<Permission> permissions) {
        Map<String, List<Permission>> grouped = new LinkedHashMap<>();
        if (permissions == null || permissions.isEmpty()) {
            return grouped;
        }
        List<Permission> sorted = permissions.stream()
            .sorted(Comparator
                .comparing((Permission p) -> groupLabel(p))
                .thenComparing(p -> p.getName() != null ? p.getName() : ""))
            .toList();
        for (Permission p : sorted) {
            String label = groupLabel(p);
            grouped.computeIfAbsent(label, k -> new ArrayList<>()).add(p);
        }
        return grouped;
    }

    /** Grupo declarado por el módulo (ADR-0057) o, si no tiene, la etiqueta derivada del recurso. */
    static String groupLabel(Permission p) {
        return p.getGroupName() != null && !p.getGroupName().isBlank()
            ? p.getGroupName() : resourceLabel(p.getResource());
    }

    public static String resourceLabel(String resource) {
        if (resource == null || resource.isBlank()) {
            return "General";
        }
        return switch (resource.trim().toLowerCase(Locale.ROOT)) {
            case "user", "users" -> "Usuarios";
            case "role", "roles", "permission", "permissions" -> "Roles y Permisos";
            case "instance", "instances" -> "Instancias";
            case "content", "contents" -> "Contenidos";
            case "cms", "page", "pages", "site", "sites" -> "CMS y Sitios";
            case "workflow", "workflows" -> "Flujos de Trabajo";
            case "object", "objects" -> "Objetos Dinámicos";
            case "catalog", "product", "products" -> "Catálogo";
            case "system" -> "Sistema";
            default -> {
                String clean = resource.trim().replace('_', ' ').replace('-', ' ');
                yield Character.toUpperCase(clean.charAt(0)) + clean.substring(1);
            }
        };
    }

    @Transactional(readOnly = true)
    public List<Permission> findAllPermissions() {
        return permissionRepository.findVisible(currentInstanceId());
    }

    @Transactional(readOnly = true)
    public Optional<Role> findRoleById(UUID id) {
        UUID instanceId = currentInstanceId();
        return roleRepository.findByIdWithPermissions(id).filter(r -> r.isVisibleIn(instanceId));
    }

    @Transactional(readOnly = true)
    public List<Permission> findPermissionsByIds(List<UUID> ids) {
        return permissionRepository.findAllById(ids);
    }

    public Role createRole(String name, String description, Integer level, List<UUID> permissionIds) {
        return createRole(name, description, level, Role.RoleScope.GLOBAL, permissionIds);
    }

    public Role createRole(String name, String description, Integer level, Role.RoleScope scope, List<UUID> permissionIds) {
        RoleAccess access = currentAccess();
        if (!access.canCreate()) {
            throw new RoleValidationException("No tiene permisos para crear roles.");
        }
        String canonical = Role.canonicalName(name);
        if (canonical == null || canonical.isBlank()) {
            throw new RoleValidationException("El nombre del rol es obligatorio.");
        }
        if (!NAME_PATTERN.matcher(canonical).matches()) {
            throw new RoleValidationException(
                "Nombre inválido: use de 2 a 50 caracteres, letras A-Z, dígitos o guión bajo, empezando por una letra.");
        }
        UUID instanceId = currentInstanceId();
        if (roleRepository.existsVisibleByName(canonical, instanceId)) {
            throw new RoleValidationException("Ya existe un rol con el nombre " + canonical + ".");
        }

        Role role = new Role();
        role.setName(canonical);
        role.setInstanceId(instanceId); // los roles personalizados siempre pertenecen a la instancia actual
        role.setScope(scope != null ? scope : Role.RoleScope.GLOBAL);
        role.setDescription(normalizeDescription(description));
        role.setLevel(validateLevel(level, access));
        role.setPermissions(resolvePermissions(permissionIds, access, List.of()));
        return accessChanged(roleRepository.save(role));
    }

    public Role updateRole(UUID id, String description, Integer level, List<UUID> permissionIds) {
        RoleAccess access = currentAccess();
        Role role = requireEditableRole(id, access);
        role.setDescription(normalizeDescription(description));
        if (!role.isSystemRole()) {
            role.setLevel(validateLevel(level, access));
        }
        role.setPermissions(resolvePermissions(permissionIds, access, role.getPermissions()));
        return accessChanged(roleRepository.save(role));
    }

    /** Actualiza únicamente los metadatos del rol (descripción y nivel) preservando sus permisos actuales. */
    public Role updateRoleDetails(UUID id, String description, Integer level) {
        RoleAccess access = currentAccess();
        Role role = requireEditableRole(id, access);
        role.setDescription(normalizeDescription(description));
        if (!role.isSystemRole()) {
            role.setLevel(validateLevel(level, access));
        }
        return accessChanged(roleRepository.save(role));
    }

    /** Actualiza únicamente los permisos asignados a un rol respetando los límites del actor actual. */
    public Role updateRolePermissions(UUID id, List<UUID> permissionIds) {
        RoleAccess access = currentAccess();
        Role role = requireEditableRole(id, access);
        role.setPermissions(resolvePermissions(permissionIds, access, role.getPermissions()));
        return accessChanged(roleRepository.save(role));
    }

    private Role requireEditableRole(UUID id, RoleAccess access) {
        Role role = findRoleById(id)
            .orElseThrow(() -> new RoleValidationException("Rol no encontrado."));
        if (role.isSuperAdmin()) {
            throw new RoleValidationException("El rol SUPER_ADMIN no se puede modificar: siempre tiene todos los permisos.");
        }
        if (!access.canEdit(role)) {
            throw new RoleValidationException(role.isSystemRole()
                ? "Solo un SUPER_ADMIN puede modificar los roles del sistema."
                : role.isGlobal()
                    ? "Solo un SUPER_ADMIN puede modificar roles globales."
                    : "No puede modificar un rol de nivel igual o superior al suyo.");
        }
        return role;
    }

    public void deleteRole(UUID id) {
        UUID instanceId = currentInstanceId();
        Role role = roleRepository.findById(id)
            .filter(r -> r.isVisibleIn(instanceId))
            .orElseThrow(() -> new RoleValidationException("Rol no encontrado."));
        if (role.isSystemRole()) {
            throw new RoleValidationException("No se pueden eliminar los roles del sistema (" + role.getName() + ").");
        }
        if (!currentAccess().canDelete(role)) {
            throw new RoleValidationException("No puede eliminar un rol de nivel igual o superior al suyo.");
        }
        roleRepository.delete(role);
        publishAccessChanged(role);
    }

    /** ADR-0057: cambió lo que pueden hacer quienes tienen este rol; sus sesiones se recalculan. */
    private Role accessChanged(Role role) {
        publishAccessChanged(role);
        return role;
    }

    private void publishAccessChanged(Role role) {
        if (role == null) return;
        platformAPI.publishEvent(new AccessChangedEvent(role.getInstanceId(), null));
    }

    /**
     * Resuelve los permisos pedidos. Quien no es SUPER_ADMIN solo puede otorgar permisos que tiene;
     * los permisos que el rol ya tenía y el actor no puede otorgar se conservan sin cambios.
     */
    private List<Permission> resolvePermissions(List<UUID> permissionIds, RoleAccess access,
                                                List<Permission> current) {
        List<UUID> unique = permissionIds == null ? List.of() : new ArrayList<>(new LinkedHashSet<>(permissionIds));
        for (UUID id : unique) {
            if (!access.canGrant(id)) {
                throw new RoleValidationException("No puede otorgar permisos que usted no tiene.");
            }
        }
        List<Permission> result = new ArrayList<>();
        if (!unique.isEmpty()) {
            List<Permission> found = permissionRepository.findAllById(unique);
            if (found.size() != unique.size()) {
                throw new RoleValidationException("Uno o más permisos seleccionados no existen.");
            }
            UUID instanceId = currentInstanceId();
            if (found.stream().anyMatch(p -> p.getInstanceId() != null && !p.getInstanceId().equals(instanceId))) {
                throw new RoleValidationException("Uno o más permisos seleccionados no existen.");
            }
            result.addAll(found);
        }
        if (current != null) {
            for (Permission p : current) {
                // Se conservan los que el actor no puede dar y los obsoletos, que el gestor ya no muestra
                if ((!access.canGrant(p) || p.isDeprecated()) && !result.contains(p)) result.add(p);
            }
        }
        return result;
    }

    private UUID currentInstanceId() {
        UUID instanceId = platformAPI.currentTenant() != null ? platformAPI.currentTenant().instanceId() : null;
        if (instanceId == null) {
            throw new RoleValidationException("No hay una instancia activa en la sesión.");
        }
        return instanceId;
    }

    private static String normalizeDescription(String description) {
        String d = description == null ? "" : description.trim();
        if (d.length() > MAX_DESCRIPTION_LENGTH) {
            throw new RoleValidationException("La descripción no puede superar " + MAX_DESCRIPTION_LENGTH + " caracteres.");
        }
        return d;
    }

    private static int validateLevel(Integer level, RoleAccess access) {
        int max = access.getMaxLevel();
        int value = level == null ? Math.min(DEFAULT_CUSTOM_LEVEL, max) : level;
        if (value < 1 || value > max) {
            throw new RoleValidationException("El nivel debe estar entre 1 y " + max + ".");
        }
        return value;
    }
}
