package io.blocktics.permissions.service;

import io.blocktics.auth.domain.Permission;
import io.blocktics.auth.domain.Role;

import java.util.Set;
import java.util.UUID;

/**
 * Qué puede hacer el usuario actual en la gestión de roles.
 *
 * <ul>
 *   <li>SUPER_ADMIN: todo, salvo modificar SUPER_ADMIN y borrar roles del sistema.</li>
 *   <li>Resto (ej. ADMIN): solo roles personalizados con nivel inferior al suyo, y solo puede
 *       otorgar permisos que él mismo tiene. Los roles globales (los del sistema) son compartidos
 *       por todas las instancias, así que no puede modificarlos.</li>
 *   <li>El aislamiento por instancia lo aplica {@link PermissionFacade}: solo se ven roles globales
 *       y los de la instancia actual.</li>
 * </ul>
 */
public final class RoleAccess {

    private final boolean superAdmin;
    private final int level;
    private final Set<UUID> ownPermissionIds;

    RoleAccess(boolean superAdmin, int level, Set<UUID> ownPermissionIds) {
        this.superAdmin = superAdmin;
        this.level = level;
        this.ownPermissionIds = Set.copyOf(ownPermissionIds);
    }

    public boolean isSuperAdmin() { return superAdmin; }

    public int getLevel() { return level; }

    /** Nivel máximo que puede asignar a un rol personalizado. */
    public int getMaxLevel() {
        return superAdmin ? PermissionFacade.MAX_CUSTOM_LEVEL
                          : Math.min(PermissionFacade.MAX_CUSTOM_LEVEL, level - 1);
    }

    public boolean canCreate() { return getMaxLevel() >= 1; }

    public boolean canEdit(Role role) {
        if (role == null || role.isSuperAdmin()) return false;
        if (superAdmin) return true;
        return !role.isGlobal() && !role.isSystemRole() && role.getLevel() != null && role.getLevel() < level;
    }

    public boolean canDelete(Role role) {
        if (role == null || role.isSystemRole()) return false;
        if (superAdmin) return true;
        return !role.isGlobal() && role.getLevel() != null && role.getLevel() < level;
    }

    public boolean canGrant(Permission permission) {
        return permission != null && (superAdmin || ownPermissionIds.contains(permission.getId()));
    }

    public boolean canGrant(UUID permissionId) {
        return superAdmin || ownPermissionIds.contains(permissionId);
    }
}
