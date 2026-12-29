package io.blocktics.objects.repository;

import io.blocktics.objects.domain.Dashboard;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface DashboardRepository extends JpaRepository<Dashboard, UUID> {
    List<Dashboard> findByInstanceIdOrderByPositionAscNameAsc(UUID instanceId);
    Optional<Dashboard> findByIdAndInstanceId(UUID id, UUID instanceId);
    Optional<Dashboard> findByInstanceIdAndCode(UUID instanceId, String code);
    boolean existsByInstanceIdAndCode(UUID instanceId, String code);
}
