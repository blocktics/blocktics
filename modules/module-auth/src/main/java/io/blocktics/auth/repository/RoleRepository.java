package io.blocktics.auth.repository;

import io.blocktics.auth.domain.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Roles globales (instance_id NULL, los del sistema) y roles personalizados por instancia.
 * Un nombre identifica a un único rol dentro de una instancia: los de instancia no pueden
 * repetir el nombre de uno global. Por eso no hay findByName(name) sin instancia.
 */
@Repository
public interface RoleRepository extends JpaRepository<Role, UUID> {

    /** Rol global (del sistema) por nombre. */
    Optional<Role> findByNameAndInstanceIdIsNull(String name);

    /** Rol visible en la instancia: global o propio de esa instancia. */
    @Query("SELECT r FROM Role r WHERE r.name = :name AND (r.instanceId IS NULL OR r.instanceId = :instanceId)")
    Optional<Role> findVisibleByName(@Param("name") String name, @Param("instanceId") UUID instanceId);

    @Query("SELECT COUNT(r) > 0 FROM Role r WHERE r.name = :name AND (r.instanceId IS NULL OR r.instanceId = :instanceId)")
    boolean existsVisibleByName(@Param("name") String name, @Param("instanceId") UUID instanceId);

    @Query("SELECT r FROM Role r WHERE r.instanceId IS NULL OR r.instanceId = :instanceId ORDER BY r.level DESC, r.name ASC")
    List<Role> findVisible(@Param("instanceId") UUID instanceId);

    @Query("SELECT r FROM Role r WHERE (r.instanceId IS NULL OR r.instanceId = :instanceId) AND r.scope = :scope ORDER BY r.level DESC, r.name ASC")
    List<Role> findVisibleByScope(@Param("instanceId") UUID instanceId, @Param("scope") Role.RoleScope scope);

    /** Roles visibles en la instancia con sus permisos (necesario con open-in-view=false). */
    @Query("SELECT DISTINCT r FROM Role r LEFT JOIN FETCH r.permissions " +
           "WHERE r.instanceId IS NULL OR r.instanceId = :instanceId ORDER BY r.level DESC, r.name ASC")
    List<Role> findVisibleWithPermissions(@Param("instanceId") UUID instanceId);

    @Query("SELECT DISTINCT r FROM Role r LEFT JOIN FETCH r.permissions " +
           "WHERE (r.instanceId IS NULL OR r.instanceId = :instanceId) AND r.scope = :scope ORDER BY r.level DESC, r.name ASC")
    List<Role> findVisibleByScopeWithPermissions(@Param("instanceId") UUID instanceId, @Param("scope") Role.RoleScope scope);

    @Query("SELECT r FROM Role r LEFT JOIN FETCH r.permissions WHERE r.id = :id")
    Optional<Role> findByIdWithPermissions(@Param("id") UUID id);
}
