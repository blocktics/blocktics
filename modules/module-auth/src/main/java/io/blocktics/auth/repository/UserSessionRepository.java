package io.blocktics.auth.repository;

import io.blocktics.auth.domain.UserSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserSessionRepository extends JpaRepository<UserSession, UUID> {

    @Query("SELECT s FROM UserSession s WHERE s.userId = :userId AND s.active = true AND s.expiresAt > :now")
    List<UserSession> findActiveSessionsByUserId(@Param("userId") UUID userId, @Param("now") LocalDateTime now);

    @Query("SELECT s FROM UserSession s WHERE s.sessionToken = :token AND s.active = true")
    Optional<UserSession> findBySessionToken(@Param("token") String token);

    @Query("SELECT COUNT(s) FROM UserSession s WHERE s.userId = :userId AND s.active = true AND s.expiresAt > :now")
    long countActiveSessionsByUserId(@Param("userId") UUID userId, @Param("now") LocalDateTime now);

    @Query("SELECT s FROM UserSession s WHERE s.expiresAt < :now AND s.active = true")
    List<UserSession> findExpiredSessions(@Param("now") LocalDateTime now);

    @Query("SELECT s FROM UserSession s WHERE s.lastActivityAt < :inactiveSince AND s.active = true")
    List<UserSession> findInactiveSessions(@Param("inactiveSince") LocalDateTime inactiveSince);

    @Modifying
    @Query("UPDATE UserSession s SET s.active = false, s.terminatedAt = :now, s.terminationReason = :reason WHERE s.userId = :userId AND s.active = true")
    int terminateAllUserSessions(@Param("userId") UUID userId, @Param("now") LocalDateTime now, @Param("reason") String reason);

    @Modifying
    @Query("UPDATE UserSession s SET s.active = false, s.terminatedAt = :now, s.terminationReason = :reason WHERE s.id = :sessionId")
    int terminateSession(@Param("sessionId") UUID sessionId, @Param("now") LocalDateTime now, @Param("reason") String reason);

    @Modifying
    @Query("UPDATE UserSession s SET s.active = false, s.terminationReason = 'EXPIRED' WHERE s.expiresAt < :now AND s.active = true")
    int cleanupExpiredSessions(@Param("now") LocalDateTime now);

    @Query("SELECT s FROM UserSession s WHERE s.ipAddress = :ipAddress AND s.createdAt > :since")
    List<UserSession> findSessionsByIpAddress(@Param("ipAddress") String ipAddress, @Param("since") LocalDateTime since);

    @Query("SELECT COUNT(s), SUM(CASE WHEN s.active = true THEN 1 ELSE 0 END), SUM(CASE WHEN s.expiresAt < :now THEN 1 ELSE 0 END) FROM UserSession s")
    List<Object[]> getSessionStats(@Param("now") LocalDateTime now);
}
