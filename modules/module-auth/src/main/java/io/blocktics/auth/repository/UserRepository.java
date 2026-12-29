package io.blocktics.auth.repository;

import io.blocktics.auth.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByUsername(String username);


    Optional<User> findByEmail(String email);

    List<User> findByInstanceId(UUID instanceId);
    /** Bloquea la fila hasta el fin de la transacción. */
    @Query(value = "SELECT id FROM users WHERE id = :id FOR UPDATE", nativeQuery = true)
    Optional<UUID> lockById(@Param("id") UUID id);
    Optional<User> findByIdAndInstanceId(UUID id, UUID instanceId);
    boolean existsByIdAndInstanceId(UUID id, UUID instanceId);

    boolean existsByUsername(String username);

    boolean existsByEmail(String email);

    @Query("SELECT u FROM User u WHERE u.instance.id = :instanceId AND u.status = 'ACTIVE'")
    List<User> findActiveUsersByInstance(@Param("instanceId") UUID instanceId);

    /** El username es único por instancia (RULE-USER-001): puede haber uno por tenant. */
    List<User> findByUsernameIn(Collection<String> usernames);

    @Query("SELECT DISTINCT u FROM User u JOIN u.roles r WHERE u.status = 'ACTIVE' AND r.name IN :roleNames")
    List<User> findActiveByRoleNames(@Param("roleNames") Collection<String> roleNames);

    @Query("SELECT COUNT(u) FROM User u WHERE u.instance.id = :instanceId")
    long countByInstanceId(@Param("instanceId") UUID instanceId);
}
