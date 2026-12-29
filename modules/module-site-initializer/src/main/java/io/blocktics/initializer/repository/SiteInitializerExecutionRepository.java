package io.blocktics.initializer.repository;

import io.blocktics.initializer.domain.SiteInitializerExecution;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SiteInitializerExecutionRepository extends JpaRepository<SiteInitializerExecution, UUID> {

    boolean existsByInstanceIdAndHandlerIdAndStatus(UUID instanceId,
                                                    String handlerId,
                                                    SiteInitializerExecution.Status status);

    Optional<SiteInitializerExecution> findByInstanceIdAndHandlerId(UUID instanceId, String handlerId);

    List<SiteInitializerExecution> findByInstanceId(UUID instanceId);
}
