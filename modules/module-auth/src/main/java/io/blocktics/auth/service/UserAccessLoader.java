package io.blocktics.auth.service;

import io.blocktics.auth.domain.Role;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.PermissionRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Pone en el usuario los permisos de sus roles globales, para que lleguen a la sesión como
 * autoridades (ADR-0057). Los roles de sitio no se cargan aquí: los resuelve {@code AccessService}
 * por sitio.
 */
@Component
public class UserAccessLoader {

    private final PermissionRepository permissionRepository;
    private final AccessVersion accessVersion;

    public UserAccessLoader(PermissionRepository permissionRepository, AccessVersion accessVersion) {
        this.permissionRepository = permissionRepository;
        this.accessVersion = accessVersion;
    }

    @Transactional(readOnly = true)
    public User load(User user) {
        if (user == null) return null;
        long version = accessVersion.current();
        List<UUID> roleIds = user.getRoles() == null ? List.of()
            : user.getRoles().stream().map(Role::getId).filter(java.util.Objects::nonNull).toList();
        Set<String> names = roleIds.isEmpty() ? Set.of() : permissionRepository.findNamesByRoleIds(roleIds);
        user.setGrantedPermissions(names);
        user.setAccessVersion(version);
        return user;
    }
}
