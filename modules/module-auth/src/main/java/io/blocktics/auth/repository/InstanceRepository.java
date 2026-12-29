package io.blocktics.auth.repository;

import io.blocktics.auth.domain.Instance;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface InstanceRepository extends JpaRepository<Instance, UUID> {

    Optional<Instance> findByDomain(String domain);

    boolean existsByDomain(String domain);

    long countByStatus(Instance.InstanceStatus status);
}
