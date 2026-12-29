package io.blocktics.auth.passkey;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserPasskeyRepository extends JpaRepository<UserPasskey, UUID> {
    Optional<UserPasskey> findByCredentialId(String credentialId);
    List<UserPasskey> findByUserIdOrderByCreatedAtDesc(UUID userId);
    List<UserPasskey> findByInstanceIdAndUserIdOrderByCreatedAtDesc(UUID instanceId, UUID userId);
    long countByUserId(UUID userId);
    long deleteByUserId(UUID userId);
    Optional<UserPasskey> findByIdAndInstanceIdAndUserId(UUID id, UUID instanceId, UUID userId);
}
