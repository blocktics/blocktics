package io.blocktics.auth.repository;

import io.blocktics.auth.domain.MfaSecret;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface MfaSecretRepository extends JpaRepository<MfaSecret, UUID> {

    Optional<MfaSecret> findByUserId(UUID userId);

    @Query("SELECT CASE WHEN COUNT(m) > 0 THEN true ELSE false END FROM MfaSecret m WHERE m.userId = :userId AND m.enabled = true")
    boolean isMfaEnabled(@Param("userId") UUID userId);

    @Query("SELECT COUNT(m) FROM MfaSecret m WHERE m.enabled = true")
    long countEnabledMfa();

    /**
     * Desactiva MFA eliminando el secreto y los códigos de respaldo. Se borra la fila porque
     * secret_key es NOT NULL; setupMfa crea una nueva al reactivar.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM MfaSecret m WHERE m.userId = :userId")
    int disableMfa(@Param("userId") UUID userId);

    @Query("SELECT COUNT(m), SUM(CASE WHEN m.enabled = true THEN 1 ELSE 0 END), AVG(m.failedAttempts) FROM MfaSecret m")
    Object[] getMfaStats();
}
