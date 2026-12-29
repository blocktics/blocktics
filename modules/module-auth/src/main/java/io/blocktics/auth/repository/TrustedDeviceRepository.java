package io.blocktics.auth.repository;

import io.blocktics.auth.domain.TrustedDevice;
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
public interface TrustedDeviceRepository extends JpaRepository<TrustedDevice, UUID> {

    Optional<TrustedDevice> findByUserIdAndDeviceFingerprint(UUID userId, String deviceFingerprint);

    @Query("SELECT d FROM TrustedDevice d WHERE d.userId = :userId AND d.trusted = true AND (d.trustExpiresAt IS NULL OR d.trustExpiresAt > :now)")
    List<TrustedDevice> findTrustedDevicesByUserId(@Param("userId") UUID userId, @Param("now") LocalDateTime now);

    @Query("SELECT d FROM TrustedDevice d WHERE d.trusted = true AND d.trustExpiresAt < :now")
    List<TrustedDevice> findExpiredTrustedDevices(@Param("now") LocalDateTime now);

    @Query("SELECT COUNT(d) FROM TrustedDevice d WHERE d.userId = :userId AND d.trusted = true AND (d.trustExpiresAt IS NULL OR d.trustExpiresAt > :now)")
    long countTrustedDevicesByUserId(@Param("userId") UUID userId, @Param("now") LocalDateTime now);

    @Modifying
    @Query("UPDATE TrustedDevice d SET d.trusted = false WHERE d.trusted = true AND d.trustExpiresAt < :now")
    int expireTrustedDevices(@Param("now") LocalDateTime now);

    @Query("SELECT d FROM TrustedDevice d WHERE d.riskScore >= :threshold ORDER BY d.riskScore DESC")
    List<TrustedDevice> findHighRiskDevices(@Param("threshold") int threshold);

    @Query("SELECT d FROM TrustedDevice d WHERE d.ipAddress = :ipAddress AND d.lastLoginAt > :since")
    List<TrustedDevice> findDevicesByIpAddress(@Param("ipAddress") String ipAddress, @Param("since") LocalDateTime since);

    @Query("SELECT COUNT(d), SUM(CASE WHEN d.trusted = true THEN 1 ELSE 0 END), AVG(d.riskScore) FROM TrustedDevice d")
    Object[] getDeviceStats();
}
