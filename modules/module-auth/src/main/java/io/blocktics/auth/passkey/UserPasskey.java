package io.blocktics.auth.passkey;

import io.blocktics.platform.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.UUID;

/** Passkey registrada por un usuario (ADR-0062). Contiene la clave pública, nunca la privada. */
@Entity
@Table(name = "user_passkeys")
public class UserPasskey extends BaseEntity {

    @Column(name = "instance_id", nullable = false, updatable = false)
    private UUID instanceId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    /** Identificador de la credencial en base64url. */
    @Column(name = "credential_id", nullable = false, updatable = false, unique = true, length = 1400)
    private String credentialId;

    @Column(name = "public_key", nullable = false, updatable = false)
    private byte[] publicKey;

    @Column(name = "signature_count", nullable = false)
    private long signatureCount;

    @Column(name = "uv_initialized", nullable = false)
    private boolean uvInitialized;

    @Column(name = "backup_eligible", nullable = false)
    private boolean backupEligible;

    @Column(name = "backup_state", nullable = false)
    private boolean backupState;

    /** Valores separados por comas ("internal,hybrid"). */
    @Column(name = "transports", nullable = false, length = 200)
    private String transports = "";

    @Column(name = "attestation_object", nullable = false, updatable = false)
    private byte[] attestationObject;

    @Column(name = "client_data_json", updatable = false)
    private byte[] clientDataJson;

    @Column(name = "label", nullable = false, length = 60)
    private String label;

    @Column(name = "last_used_at")
    private LocalDateTime lastUsedAt;

    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }

    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }

    public String getCredentialId() { return credentialId; }
    public void setCredentialId(String credentialId) { this.credentialId = credentialId; }

    public byte[] getPublicKey() { return publicKey; }
    public void setPublicKey(byte[] publicKey) { this.publicKey = publicKey; }

    public long getSignatureCount() { return signatureCount; }
    public void setSignatureCount(long signatureCount) { this.signatureCount = signatureCount; }

    public boolean isUvInitialized() { return uvInitialized; }
    public void setUvInitialized(boolean uvInitialized) { this.uvInitialized = uvInitialized; }

    public boolean isBackupEligible() { return backupEligible; }
    public void setBackupEligible(boolean backupEligible) { this.backupEligible = backupEligible; }

    public boolean isBackupState() { return backupState; }
    public void setBackupState(boolean backupState) { this.backupState = backupState; }

    public String getTransports() { return transports; }
    public void setTransports(String transports) { this.transports = transports; }

    public byte[] getAttestationObject() { return attestationObject; }
    public void setAttestationObject(byte[] attestationObject) { this.attestationObject = attestationObject; }

    public byte[] getClientDataJson() { return clientDataJson; }
    public void setClientDataJson(byte[] clientDataJson) { this.clientDataJson = clientDataJson; }

    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }

    public LocalDateTime getLastUsedAt() { return lastUsedAt; }
    public void setLastUsedAt(LocalDateTime lastUsedAt) { this.lastUsedAt = lastUsedAt; }
}
