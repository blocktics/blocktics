package io.blocktics.auth.repository;

import io.blocktics.auth.domain.PersonalApiToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PersonalApiTokenRepository extends JpaRepository<PersonalApiToken, UUID> {
    List<PersonalApiToken> findByInstanceIdAndUserIdOrderByCreatedAtDesc(UUID instanceId, UUID userId);
    Optional<PersonalApiToken> findByIdAndInstanceIdAndUserId(UUID id, UUID instanceId, UUID userId);
    Optional<PersonalApiToken> findByTokenHashAndRevokedFalse(String tokenHash);

    long countByUserIdAndRevokedFalseAndExpiresAtAfter(UUID userId, OffsetDateTime now);

    /** Sin pasar por la entidad: dos peticiones a la vez con el mismo token chocarían por su versión. */
    @Modifying
    @Query("UPDATE PersonalApiToken t SET t.lastUsedAt = :now WHERE t.id = :id AND (t.lastUsedAt IS NULL OR t.lastUsedAt < :before)")
    int touch(@Param("id") UUID id, @Param("now") OffsetDateTime now, @Param("before") OffsetDateTime before);

    @Modifying
    @Query("UPDATE PersonalApiToken t SET t.revoked = true WHERE t.userId = :userId AND t.revoked = false")
    int revokeAll(@Param("userId") UUID userId);
}
