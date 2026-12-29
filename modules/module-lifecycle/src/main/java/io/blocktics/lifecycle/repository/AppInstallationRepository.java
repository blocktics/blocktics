package io.blocktics.lifecycle.repository;

import io.blocktics.lifecycle.domain.AppInstallation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AppInstallationRepository extends JpaRepository<AppInstallation, UUID> {

    List<AppInstallation> findByInstanceId(UUID instanceId);

    List<AppInstallation> findByInstanceIdAndStatus(UUID instanceId, AppInstallation.AppStatus status);

    Optional<AppInstallation> findByInstanceIdAndAppName(UUID instanceId, String appName);

    boolean existsByInstanceIdAndAppName(UUID instanceId, String appName);
}
