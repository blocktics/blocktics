package io.blocktics.users.service;

import io.blocktics.auth.service.SessionManagementService;
import io.blocktics.auth.passkey.PasskeyService;
import io.blocktics.auth.service.PersonalApiTokenService;
import io.blocktics.auth.domain.Role;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.domain.UserSiteRole;
import io.blocktics.auth.repository.RoleRepository;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.repository.UserSiteRoleRepository;
import io.blocktics.auth.repository.InstanceRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.event.AccessChangedEvent;
import io.blocktics.platform.security.AccessService;
import io.blocktics.users.dto.UserDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Transactional
public class UserManagementService {

    private static final Logger log = LoggerFactory.getLogger(UserManagementService.class);

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final UserSiteRoleRepository userSiteRoleRepository;
    private final PasswordEncoder passwordEncoder;
    private final InstanceRepository instanceRepository;
    private final PlatformAPI platformAPI;
    private final PasskeyService passkeyService;
    private final PersonalApiTokenService apiTokenService;
    private final SessionManagementService sessionManagementService;

    public UserManagementService(UserRepository userRepository,
                                  RoleRepository roleRepository,
                                  PasswordEncoder passwordEncoder,
                                  InstanceRepository instanceRepository,
                                  PlatformAPI platformAPI,
                                  PasskeyService passkeyService,
                                  PersonalApiTokenService apiTokenService,
                                  SessionManagementService sessionManagementService) {
        this(userRepository, roleRepository, null, passwordEncoder, instanceRepository, platformAPI, passkeyService, apiTokenService, sessionManagementService);
    }

    @Autowired
    public UserManagementService(UserRepository userRepository,
                                  RoleRepository roleRepository,
                                  UserSiteRoleRepository userSiteRoleRepository,
                                  PasswordEncoder passwordEncoder,
                                  InstanceRepository instanceRepository,
                                  PlatformAPI platformAPI,
                                  PasskeyService passkeyService,
                                  PersonalApiTokenService apiTokenService,
                                  SessionManagementService sessionManagementService) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.userSiteRoleRepository = userSiteRoleRepository;
        this.passwordEncoder = passwordEncoder;
        this.instanceRepository = instanceRepository;
        this.platformAPI = platformAPI;
        this.passkeyService = passkeyService;
        this.apiTokenService = apiTokenService;
        this.sessionManagementService = sessionManagementService;
    }

    private AccessService access;

    /** ADR-0057 fase 4: quien no es ADMIN gestiona usuarios solo dentro de lo que él mismo puede hacer. */
    @Autowired(required = false)
    void setAccess(AccessService access) {
        this.access = access;
    }

    @Transactional(readOnly = true)
    public List<UserDto> findAll() {
        return findByInstance(currentInstanceId());
    }

    @Transactional(readOnly = true)
    public List<UserDto> findByInstance(UUID instanceId) {
        return userRepository.findByInstanceId(requireCurrentInstance(instanceId)).stream()
            .map(UserDto::from)
            .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public Optional<UserDto> findById(UUID id) {
        return userRepository.findByIdAndInstanceId(id, currentInstanceId()).map(UserDto::from);
    }

    public UserDto create(UserDto dto) {
        if (dto.getUsername() == null || dto.getUsername().isBlank()) {
            throw new IllegalArgumentException("username es requerido");
        }
        if (dto.getEmail() == null || dto.getEmail().isBlank()) {
            throw new IllegalArgumentException("email es requerido");
        }
        if (dto.getNewPassword() == null || dto.getNewPassword().isBlank()) {
            throw new IllegalArgumentException("password es requerido para nuevo usuario");
        }

        List<Role> roles = resolveRoles(dto.getRoleNames());
        requireGrantable(roles);

        User user = new User();
        user.setUsername(dto.getUsername().trim());
        user.setEmail(dto.getEmail().trim().toLowerCase());
        user.setPasswordHash(passwordEncoder.encode(dto.getNewPassword()));
        user.setFirstName(dto.getFirstName() != null ? dto.getFirstName() : "");
        user.setLastName(dto.getLastName() != null ? dto.getLastName() : "");
        user.setStatus(parseStatus(dto.getStatus(), User.UserStatus.ACTIVE));
        UUID instanceId = currentInstanceId();
        user.setInstance(instanceRepository.findById(instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Instancia no encontrada: " + instanceId)));
        user.setOrganizationId(currentOrganizationId());
        user.setLocale(dto.getLocale() != null ? dto.getLocale() : "es");
        user.setTimezone(dto.getTimezone());
        user.setProfileData(dto.getProfileData());
        user.setPreferences(dto.getPreferences());
        user.setRoles(roles);

        User saved = userRepository.save(user);
        log.info("Usuario creado: {}", saved.getUsername());
        return UserDto.from(saved);
    }

    public UserDto update(UUID id, UserDto dto) {
        User user = userRepository.findByIdAndInstanceId(id, currentInstanceId())
            .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado: " + id));
        if (hasSuperAdminRole(user) && !isSuperAdmin()) {
            throw new IllegalArgumentException("No tiene permisos para modificar a un SUPER_ADMIN");
        }
        requireManageable(user);

        boolean wasActive = user.getStatus() == User.UserStatus.ACTIVE;
        if (dto.getEmail() != null && !dto.getEmail().isBlank()) {
            user.setEmail(dto.getEmail().trim().toLowerCase());
        }
        if (dto.getFirstName() != null) user.setFirstName(dto.getFirstName());
        if (dto.getLastName() != null) user.setLastName(dto.getLastName());
        if (dto.getStatus() != null) user.setStatus(parseStatus(dto.getStatus(), user.getStatus()));
        if (dto.getOrganizationId() != null && !dto.getOrganizationId().equals(user.getOrganizationId())) {
            if (!isSuperAdmin()) {
                throw new IllegalArgumentException("No tiene permisos para modificar la organización del usuario");
            }
            user.setOrganizationId(dto.getOrganizationId());
        }
        if (dto.getLocale() != null) user.setLocale(dto.getLocale());
        if (dto.getTimezone() != null) user.setTimezone(dto.getTimezone());
        if (dto.getProfileData() != null) user.setProfileData(dto.getProfileData());
        if (dto.getPreferences() != null) user.setPreferences(dto.getPreferences());
        if (dto.getRoleNames() != null) {
            List<Role> roles = resolveRoles(dto.getRoleNames());
            requireGrantable(roles);
            user.setRoles(roles);
        }

        if (dto.getNewPassword() != null && !dto.getNewPassword().isBlank()) {
            user.setPasswordHash(passwordEncoder.encode(dto.getNewPassword()));
        }

        User saved = userRepository.save(user);
        if (dto.getNewPassword() != null && !dto.getNewPassword().isBlank()) {
            revokeStandingAccess(saved, "PASSWORD_SET_BY_ADMIN");
            sessionManagementService.terminateAllUserSessions(saved.getId(), "PASSWORD_CHANGED", "ADMIN");   // RULE-SESSION-005
        } else if (!wasActive && saved.getStatus() == User.UserStatus.ACTIVE) {
            revokeStandingAccess(saved, "ACCOUNT_REACTIVATED");
        }
        accessChanged(saved.getId());
        log.info("Usuario actualizado: {}", saved.getId());
        return UserDto.from(saved);
    }

    public void delete(UUID id) {
        User user = userRepository.findByIdAndInstanceId(id, currentInstanceId())
            .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado: " + id));
        boolean targetIsSuperAdmin = hasSuperAdminRole(user);
        if (targetIsSuperAdmin && !isSuperAdmin()) {
            throw new IllegalArgumentException("No tiene permisos para eliminar a un SUPER_ADMIN");
        }
        requireManageable(user);

        userRepository.deleteById(id);
        accessChanged(id);
        log.info("Usuario eliminado: {}", id);
    }

    /** Lo que sigue dando acceso sin la contraseña: RULE-AUTH-009 y RULE-AUTH-010. */
    private void revokeStandingAccess(User user, String reason) {
        passkeyService.revokeAll(user, reason);
        apiTokenService.revokeAll(user.getId(), reason);
    }

    public UserDto changeStatus(UUID id, User.UserStatus newStatus) {
        User user = userRepository.findByIdAndInstanceId(id, currentInstanceId())
            .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado: " + id));
        boolean targetIsSuperAdmin = hasSuperAdminRole(user);
        if (targetIsSuperAdmin && !isSuperAdmin()) {
            throw new IllegalArgumentException("No tiene permisos para modificar el estado de un SUPER_ADMIN");
        }
        requireManageable(user);
        if (newStatus == User.UserStatus.ACTIVE && user.getStatus() != User.UserStatus.ACTIVE) {
            revokeStandingAccess(user, "ACCOUNT_REACTIVATED");
        }
        user.setStatus(newStatus);
        UserDto result = UserDto.from(userRepository.save(user));
        accessChanged(id);
        return result;
    }

    /**
     * Roles globales / de instancia que el usuario actual puede asignar. SUPER_ADMIN solo aparece si el actor es SUPER_ADMIN;
     * resolveRoles() vuelve a validarlo en el servidor.
     */
    @Transactional(readOnly = true)
    public List<Role> findAssignableRoles() {
        boolean actorIsSuperAdmin = isSuperAdmin();
        return roleRepository.findVisible(currentInstanceId()).stream()
            .filter(r -> !r.isSiteRole())
            .filter(r -> actorIsSuperAdmin || !r.isSuperAdmin())
            .filter(r -> canGrant(r, null))
            .collect(Collectors.toList());
    }

    /** Roles de sitio (scope = SITE) visibles y asignables en la instancia actual. */
    @Transactional(readOnly = true)
    public List<Role> findAssignableSiteRoles() {
        return roleRepository.findVisibleByScope(currentInstanceId(), Role.RoleScope.SITE).stream()
            .filter(r -> canGrantSomewhere(r))
            .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<UserSiteRole> findSiteRolesForUser(UUID userId) {
        if (userSiteRoleRepository == null || userId == null) {
            return List.of();
        }
        return userSiteRoleRepository.findByUserIdAndInstanceId(userId, currentInstanceId());
    }

    public UserSiteRole assignSiteRole(UUID userId, UUID siteId, UUID roleId) {
        if (userSiteRoleRepository == null) {
            throw new IllegalStateException("Repositorio de roles de sitio no disponible.");
        }
        if (siteId == null || roleId == null) {
            throw new IllegalArgumentException("Debes seleccionar un sitio y un rol de sitio.");
        }
        UUID instanceId = currentInstanceId();
        User user = userRepository.findByIdAndInstanceId(userId, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado: " + userId));
        if (hasSuperAdminRole(user) && !isSuperAdmin()) {
            throw new IllegalArgumentException("No tiene permisos para modificar a un SUPER_ADMIN");
        }
        Role role = roleRepository.findById(roleId)
            .filter(r -> r.isVisibleIn(instanceId))
            .orElseThrow(() -> new IllegalArgumentException("Rol no encontrado."));
        if (!role.isSiteRole()) {
            throw new IllegalArgumentException("El rol seleccionado no es un rol de sitio.");
        }
        requireManageable(user);
        if (!canGrant(role, siteId)) {
            throw new IllegalArgumentException("No puede asignar el rol " + role.getName() + " en ese sitio: incluye permisos que usted no tiene allí.");
        }
        if (userSiteRoleRepository.existsByUserIdAndSiteIdAndRole_Id(userId, siteId, roleId)) {
            throw new IllegalArgumentException("El usuario ya tiene asignado el rol " + role.getName() + " en ese sitio.");
        }
        UserSiteRole saved = userSiteRoleRepository.save(new UserSiteRole(instanceId, userId, siteId, role));
        accessChanged(userId);
        return saved;
    }

    public void removeSiteRole(UUID userId, UUID assignmentId) {
        if (userSiteRoleRepository == null || assignmentId == null) {
            return;
        }
        UUID instanceId = currentInstanceId();
        User user = userRepository.findByIdAndInstanceId(userId, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado: " + userId));
        if (hasSuperAdminRole(user) && !isSuperAdmin()) {
            throw new IllegalArgumentException("No tiene permisos para modificar a un SUPER_ADMIN");
        }
        requireManageable(user);
        if (!isInstanceAdmin()) {
            UserSiteRole assignment = userSiteRoleRepository.findByUserIdAndInstanceId(userId, instanceId).stream()
                .filter(a -> assignmentId.equals(a.getId()))
                .findFirst().orElse(null);
            if (assignment != null && !canGrant(assignment.getRole(), assignment.getSiteId())) {
                throw new IllegalArgumentException("No puede quitar ese rol de sitio: incluye permisos que usted no tiene allí.");
            }
        }
        userSiteRoleRepository.deleteByIdAndUserIdAndInstanceId(assignmentId, userId, instanceId);
        accessChanged(userId);
    }

    private User.UserStatus parseStatus(String status, User.UserStatus defaultStatus) {
        if (status == null || status.isBlank()) return defaultStatus;
        try {
            return User.UserStatus.valueOf(status.toUpperCase());
        } catch (IllegalArgumentException e) {
            return defaultStatus;
        }
    }

    private List<Role> resolveRoles(List<String> roleNames) {
        if (roleNames == null || roleNames.isEmpty()) return new ArrayList<>();
        boolean actorIsSuperAdmin = isSuperAdmin();
        UUID instanceId = currentInstanceId();
        List<Role> roles = new ArrayList<>();
        for (String raw : roleNames) {
            String canonical = Role.canonicalName(raw);
            if (canonical == null || canonical.isBlank()) continue;
            if (Role.isSuperAdminName(canonical) && !actorIsSuperAdmin) {
                throw new IllegalArgumentException("No tiene permisos para asignar el rol SUPER_ADMIN");
            }
            // Solo roles globales/de instancia (no roles de sitio, que se asignan en user_site_roles).
            roleRepository.findVisibleByName(canonical, instanceId)
                .filter(r -> !r.isSiteRole())
                .filter(r -> !roles.contains(r))
                .ifPresent(roles::add);
        }
        return roles;
    }

    // ── ADR-0057 fase 4: gestionar usuarios sin escalar privilegios ─────────────

    /** ADMIN o SUPER_ADMIN de la instancia: las reglas de siempre (solo SUPER_ADMIN está reservado). */
    private boolean isInstanceAdmin() {
        try {
            var user = platformAPI.currentUser();
            return user != null && user.roles() != null && user.roles().stream()
                .map(Role::canonicalName)
                .anyMatch(n -> Role.PredefinedRoles.ADMIN.name().equals(n) || Role.PredefinedRoles.SUPER_ADMIN.name().equals(n));
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean isAdminRole(Role role) {
        String name = Role.canonicalName(role.getName());
        return Role.PredefinedRoles.ADMIN.name().equals(name) || Role.PredefinedRoles.SUPER_ADMIN.name().equals(name);
    }

    /**
     * Quien no es ADMIN solo concede un rol si tiene cada uno de sus permisos (rol global: con un rol global;
     * rol de sitio: en ese sitio). ADMIN y SUPER_ADMIN no se conceden así.
     */
    boolean canGrant(Role role, UUID siteId) {
        if (role == null) return false;
        if (isInstanceAdmin()) return true;
        if (isAdminRole(role) || access == null) return false;
        return role.getPermissions() == null || role.getPermissions().stream()
            .allMatch(p -> access.can(p.getName(), siteId));
    }

    /** Para la lista de roles de sitio: tiene cada permiso del rol en algún sitio (la asignación se valida por sitio). */
    private boolean canGrantSomewhere(Role role) {
        if (isInstanceAdmin()) return true;
        if (isAdminRole(role) || access == null) return false;
        return role.getPermissions() == null || role.getPermissions().stream()
            .allMatch(p -> !access.sitesWhere(p.getName()).isEmpty());
    }

    private void requireGrantable(List<Role> roles) {
        for (Role role : roles) {
            if (!canGrant(role, null)) {
                throw new IllegalArgumentException("No puede asignar el rol " + role.getName() + ": incluye permisos que usted no tiene.");
            }
        }
    }

    /** Quien no es ADMIN no modifica a un usuario con más acceso que él: debe poder conceder cada rol global suyo. */
    private void requireManageable(User target) {
        if (isInstanceAdmin()) return;
        List<Role> roles = target.getRoles() != null ? target.getRoles() : List.of();
        for (Role role : roles) {
            if (!canGrant(role, null)) {
                throw new IllegalArgumentException("No puede modificar a este usuario: tiene roles con permisos que usted no tiene.");
            }
        }
    }

    private static boolean hasSuperAdminRole(User user) {
        return user.getRoles() != null && user.getRoles().stream().anyMatch(Role::isSuperAdmin);
    }

    private boolean isSuperAdmin() {
        try {
            var user = platformAPI.currentUser();
            return user != null && user.roles() != null
                && user.roles().stream().anyMatch(Role::isSuperAdminName);
        } catch (Exception e) {
            return false;
        }
    }

    private UUID currentInstanceId() {
        return platformAPI.currentTenant().instanceId();
    }

    /** ADR-0057: las sesiones de este usuario recalculan sus permisos en la siguiente petición. */
    /** Passkeys de un usuario de esta instancia (ADR-0062); vacío si están apagadas. */
    public List<PasskeyService.View> findPasskeys(UUID userId) {
        if (!passkeyService.isEnabled()) return List.of();
        return userRepository.findByIdAndInstanceId(userId, currentInstanceId()).map(passkeyService::list).orElse(List.of());
    }

    public void removePasskey(UUID userId, UUID passkeyId, UUID adminId, String ip, String userAgent) {
        User user = userRepository.findByIdAndInstanceId(userId, currentInstanceId())
            .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado"));
        requireManageable(user);
        if (!passkeyService.removeAsAdmin(user, passkeyId, adminId, ip, userAgent)) {
            throw new IllegalArgumentException("Esa passkey ya no existe.");
        }
    }

    private void accessChanged(UUID userId) {
        try {
            platformAPI.publishEvent(new AccessChangedEvent(platformAPI.currentTenant().instanceId(), userId));
        } catch (IllegalStateException e) {
            platformAPI.publishEvent(new AccessChangedEvent(null, userId));
        }
    }

    private UUID requireCurrentInstance(UUID requestedInstanceId) {
        UUID current = currentInstanceId();
        if (!current.equals(requestedInstanceId)) {
            throw new IllegalArgumentException("El tenant solicitado no coincide con el tenant autenticado");
        }
        return current;
    }

    private UUID currentOrganizationId() {
        return platformAPI.currentTenant().organizationId();
    }
}
