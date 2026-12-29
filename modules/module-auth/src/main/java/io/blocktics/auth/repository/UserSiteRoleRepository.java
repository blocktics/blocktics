package io.blocktics.auth.repository;

import io.blocktics.auth.domain.UserSiteRole;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface UserSiteRoleRepository extends JpaRepository<UserSiteRole, UUID> {

    @Query("SELECT usr FROM UserSiteRole usr JOIN FETCH usr.role WHERE usr.userId = :userId AND usr.instanceId = :instanceId ORDER BY usr.createdAt ASC")
    List<UserSiteRole> findByUserIdAndInstanceId(@Param("userId") UUID userId, @Param("instanceId") UUID instanceId);

    @Query("SELECT usr FROM UserSiteRole usr JOIN FETCH usr.role r LEFT JOIN FETCH r.permissions WHERE usr.userId = :userId AND usr.siteId = :siteId AND usr.instanceId = :instanceId")
    List<UserSiteRole> findByUserIdAndSiteIdWithPermissions(@Param("userId") UUID userId,
                                                            @Param("siteId") UUID siteId,
                                                            @Param("instanceId") UUID instanceId);

    /** Todas las asignaciones de sitio de un usuario en una instancia, con los permisos de cada rol (ADR-0057). */
    @Query("SELECT DISTINCT usr FROM UserSiteRole usr JOIN FETCH usr.role r LEFT JOIN FETCH r.permissions WHERE usr.userId = :userId AND usr.instanceId = :instanceId")
    List<UserSiteRole> findByUserIdAndInstanceIdWithPermissions(@Param("userId") UUID userId,
                                                                @Param("instanceId") UUID instanceId);

    boolean existsByUserIdAndSiteIdAndRole_Id(UUID userId, UUID siteId, UUID roleId);

    void deleteByUserIdAndInstanceId(UUID userId, UUID instanceId);

    void deleteByIdAndUserIdAndInstanceId(UUID id, UUID userId, UUID instanceId);
}
