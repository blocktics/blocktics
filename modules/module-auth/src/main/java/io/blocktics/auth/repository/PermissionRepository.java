package io.blocktics.auth.repository;

import io.blocktics.auth.domain.Permission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Repository
public interface PermissionRepository extends JpaRepository<Permission, UUID> {

    /**
     * Busca por nombre. Desde V42 el nombre solo es único entre los permisos de plataforma
     * ({@code instance_id} nulo); para esos usar {@link #findGlobalByName(String)}.
     */
    @Query("SELECT p FROM Permission p WHERE p.name = :name AND p.instanceId IS NULL")
    Optional<Permission> findByName(@Param("name") String name);

    @Query("SELECT p FROM Permission p WHERE p.name = :name AND p.instanceId IS NULL")
    Optional<Permission> findGlobalByName(@Param("name") String name);

    @Query("SELECT COUNT(p) > 0 FROM Permission p WHERE p.name = :name AND p.instanceId IS NULL")
    boolean existsByName(@Param("name") String name);

    /** Permisos de plataforma (sin instancia). */
    @Query("SELECT p FROM Permission p WHERE p.instanceId IS NULL")
    List<Permission> findAllGlobal();

    /** Permisos dinámicos de una instancia (objetos, flujos, tableros). */
    @Query("SELECT p FROM Permission p WHERE p.instanceId = :instanceId")
    List<Permission> findByInstanceId(@Param("instanceId") UUID instanceId);

    /** Permisos visibles en una instancia: los de plataforma y los dinámicos de esa instancia. */
    @Query("SELECT p FROM Permission p WHERE p.instanceId IS NULL OR p.instanceId = :instanceId")
    List<Permission> findVisible(@Param("instanceId") UUID instanceId);

    /** Nombres de los permisos que dan los roles indicados (ADR-0057: van a la sesión). */
    @Query("SELECT DISTINCT p.name FROM Role r JOIN r.permissions p WHERE r.id IN :roleIds")
    Set<String> findNamesByRoleIds(@Param("roleIds") Collection<UUID> roleIds);
}
