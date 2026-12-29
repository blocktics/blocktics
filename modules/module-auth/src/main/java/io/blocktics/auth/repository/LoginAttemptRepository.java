package io.blocktics.auth.repository;

import io.blocktics.auth.domain.LoginAttempt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface LoginAttemptRepository extends JpaRepository<LoginAttempt, String> {

    @Query("SELECT la FROM LoginAttempt la WHERE la.lockoutUntil > :now")
    List<LoginAttempt> findLockedAccounts(@Param("now") LocalDateTime now);

    @Query("SELECT COUNT(la) FROM LoginAttempt la WHERE la.lastAttemptAt > :since AND la.attempts > 0")
    long countRecentFailedAttempts(@Param("since") LocalDateTime since);

    @Modifying
    @Query("UPDATE LoginAttempt la SET la.lockoutUntil = NULL, la.attempts = 0 WHERE la.lockoutUntil < :now")
    int unlockExpiredAccounts(@Param("now") LocalDateTime now);

    @Query("SELECT DATE(la.lastAttemptAt), COUNT(la) FROM LoginAttempt la WHERE la.lastAttemptAt >= :since GROUP BY DATE(la.lastAttemptAt)")
    List<Object[]> getDailyAttemptStats(@Param("since") LocalDateTime since);

    @Query("SELECT la FROM LoginAttempt la WHERE la.totalFailedAttempts >= :threshold ORDER BY la.totalFailedAttempts DESC")
    List<LoginAttempt> findHighRiskAccounts(@Param("threshold") int threshold);

    /** Cuentas de alto riesgo con algún intento fallido desde {@code since}: lo nuevo de la última revisión. */
    @Query("SELECT la FROM LoginAttempt la WHERE la.totalFailedAttempts >= :threshold AND la.lastAttemptAt >= :since"
        + " ORDER BY la.totalFailedAttempts DESC")
    List<LoginAttempt> findHighRiskAccountsActiveSince(@Param("threshold") int threshold, @Param("since") LocalDateTime since);
}
