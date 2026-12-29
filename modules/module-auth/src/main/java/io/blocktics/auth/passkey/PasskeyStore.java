package io.blocktics.auth.passkey;

import io.blocktics.auth.domain.User;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.webauthn.api.AuthenticatorTransport;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.api.CredentialRecord;
import org.springframework.security.web.webauthn.api.ImmutableCredentialRecord;
import org.springframework.security.web.webauthn.api.ImmutablePublicKeyCose;
import org.springframework.security.web.webauthn.api.ImmutablePublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialType;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.management.PublicKeyCredentialUserEntityRepository;
import org.springframework.security.web.webauthn.management.UserCredentialRepository;

import java.nio.ByteBuffer;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Une los repositorios que pide Spring Security con {@code user_passkeys}. El identificador que recibe el dispositivo
 * es el UUID del usuario: las cuentas nunca se buscan por nombre, que solo es único por instancia (RULE-USER-001).
 */
class PasskeyStore implements UserCredentialRepository {

    private final UserPasskeyRepository repository;

    PasskeyStore(UserPasskeyRepository repository) {
        this.repository = repository;
    }

    static Bytes handleOf(UUID userId) {
        return new Bytes(ByteBuffer.allocate(16)
            .putLong(userId.getMostSignificantBits()).putLong(userId.getLeastSignificantBits()).array());
    }

    static UUID userIdOf(Bytes handle) {
        byte[] bytes = handle.getBytes();
        if (bytes.length != 16) throw new IllegalArgumentException("Identificador de usuario no válido");
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        return new UUID(buffer.getLong(), buffer.getLong());
    }

    /** Usuario de la sesión actual, o {@code null}. */
    static User currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof User user ? user : null;
    }

    @Override
    public void save(CredentialRecord record) {
        String credentialId = record.getCredentialId().toBase64UrlString();
        UserPasskey passkey = repository.findByCredentialId(credentialId).orElse(null);
        if (passkey == null) {
            User owner = currentUser();
            if (owner == null || owner.getInstance() == null
                    || !handleOf(owner.getId()).equals(record.getUserEntityUserId())) {
                throw new IllegalStateException("La passkey no corresponde al usuario de la sesión");
            }
            passkey = new UserPasskey();
            passkey.setInstanceId(owner.getInstance().getId());
            passkey.setUserId(owner.getId());
            passkey.setCredentialId(credentialId);
            passkey.setPublicKey(record.getPublicKey().getBytes());
            passkey.setAttestationObject(record.getAttestationObject().getBytes());
            passkey.setClientDataJson(record.getAttestationClientDataJSON() == null
                ? null : record.getAttestationClientDataJSON().getBytes());
            passkey.setLabel(record.getLabel());
            passkey.setBackupEligible(record.isBackupEligible());
            passkey.setTransports(record.getTransports().stream()
                .map(AuthenticatorTransport::getValue).sorted().collect(Collectors.joining(",")));
        } else {
            passkey.setLastUsedAt(LocalDateTime.ofInstant(record.getLastUsed(), ZoneId.systemDefault()));
        }
        passkey.setSignatureCount(record.getSignatureCount());
        passkey.setUvInitialized(record.isUvInitialized());
        passkey.setBackupState(record.isBackupState());
        repository.saveAndFlush(passkey);
    }

    @Override
    public void delete(Bytes credentialId) {
        throw new UnsupportedOperationException("Las passkeys se quitan con PasskeyService.remove");
    }

    @Override
    public CredentialRecord findByCredentialId(Bytes credentialId) {
        return repository.findByCredentialId(credentialId.toBase64UrlString()).map(PasskeyStore::toRecord).orElse(null);
    }

    @Override
    public List<CredentialRecord> findByUserId(Bytes handle) {
        return repository.findByUserIdOrderByCreatedAtDesc(userIdOf(handle)).stream().map(PasskeyStore::toRecord).toList();
    }

    private static CredentialRecord toRecord(UserPasskey passkey) {
        return ImmutableCredentialRecord.builder()
            .credentialType(PublicKeyCredentialType.PUBLIC_KEY)
            .credentialId(Bytes.fromBase64(passkey.getCredentialId()))
            .userEntityUserId(handleOf(passkey.getUserId()))
            .publicKey(new ImmutablePublicKeyCose(passkey.getPublicKey()))
            .signatureCount(passkey.getSignatureCount())
            .uvInitialized(passkey.isUvInitialized())
            .backupEligible(passkey.isBackupEligible())
            .backupState(passkey.isBackupState())
            .transports(Arrays.stream(passkey.getTransports().split(",")).filter(value -> !value.isBlank())
                .map(AuthenticatorTransport::valueOf).collect(Collectors.toUnmodifiableSet()))
            .attestationObject(new Bytes(passkey.getAttestationObject()))
            .attestationClientDataJSON(passkey.getClientDataJson() == null ? null : new Bytes(passkey.getClientDataJson()))
            .label(passkey.getLabel())
            .build();
    }

    /** No guarda nada: la identidad es la propia cuenta. */
    static class Identities implements PublicKeyCredentialUserEntityRepository {

        @Override
        public PublicKeyCredentialUserEntity findById(Bytes handle) {
            return entity(handle, handle.toBase64UrlString());
        }

        /** Spring la llama con el nombre de la sesión actual; con cualquier otro nombre no hay identidad. */
        @Override
        public PublicKeyCredentialUserEntity findByUsername(String username) {
            User user = currentUser();
            return user != null && user.getUsername().equals(username) ? entity(handleOf(user.getId()), username) : null;
        }

        @Override
        public void save(PublicKeyCredentialUserEntity entity) {
            throw new IllegalStateException("Las passkeys solo se registran para el usuario de la sesión");
        }

        @Override
        public void delete(Bytes handle) {
            throw new UnsupportedOperationException();
        }

        private static PublicKeyCredentialUserEntity entity(Bytes handle, String name) {
            return ImmutablePublicKeyCredentialUserEntity.builder().id(handle).name(name).displayName(name).build();
        }
    }
}
