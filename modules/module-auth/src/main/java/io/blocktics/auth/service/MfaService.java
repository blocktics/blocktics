package io.blocktics.auth.service;

import io.blocktics.auth.config.MfaConfig;
import io.blocktics.auth.domain.MfaSecret;
import io.blocktics.auth.domain.TrustedDevice;
import io.blocktics.auth.repository.MfaSecretRepository;
import io.blocktics.auth.repository.TrustedDeviceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class MfaService {

    private static final Logger log = LoggerFactory.getLogger(MfaService.class);

    private final MfaSecretRepository mfaSecretRepository;
    private final TrustedDeviceRepository trustedDeviceRepository;
    private final SecurityAuditService securityAuditService;
    private final MfaConfig mfaConfig;
    private final MfaAccountLabel accountLabel;

    @Value("${mfa.time-step:30}")
    private int timeStepSeconds;

    @Value("${mfa.window-size:1}")
    private int windowSize;

    @Value("${mfa.max-failed-attempts:5}")
    private int maxMfaFailedAttempts;

    @Value("${mfa.lockout-minutes:15}")
    private int mfaLockoutMinutes;

    public MfaService(MfaSecretRepository mfaSecretRepository,
                      TrustedDeviceRepository trustedDeviceRepository,
                      SecurityAuditService securityAuditService,
                      MfaConfig mfaConfig,
                      MfaAccountLabel accountLabel) {
        this.mfaSecretRepository = mfaSecretRepository;
        this.trustedDeviceRepository = trustedDeviceRepository;
        this.securityAuditService = securityAuditService;
        this.mfaConfig = mfaConfig;
        this.accountLabel = accountLabel;
    }

    public boolean isMfaGloballyEnabled() {
        return mfaConfig.isEnabled();
    }

    public boolean isMfaEnabled(UUID userId) {
        return mfaSecretRepository.isMfaEnabled(userId);
    }

    public MfaRequirementStatus isMfaRequired(UUID userId, String[] userRoles) {
        if (!mfaConfig.isEnabled()) {
            return new MfaRequirementStatus(false, "MFA deshabilitado globalmente", false, null);
        }

        if (!isMfaEnabled(userId)) {
            return new MfaRequirementStatus(false, "Usuario no tiene MFA configurado", false, null);
        }

        String forcedRole = forcedRole(userRoles);
        if (forcedRole != null) {
            return new MfaRequirementStatus(true, "MFA requerido para rol: " + forcedRole, true, forcedRole);
        }
        if (mfaConfig.isEnforceApi()) {
            return new MfaRequirementStatus(true, "El usuario tiene MFA activado", false, null);
        }

        return new MfaRequirementStatus(false, "MFA configurado pero opcional", false, null);
    }

    /** Su rol exige MFA y todavía no lo configuró: la API no le da acceso, igual que el panel. */
    public boolean mustSetUpMfa(UUID userId, String[] userRoles) {
        return mfaConfig.isEnabled() && mfaConfig.isEnforceApi()
            && forcedRole(userRoles) != null && !isMfaEnabled(userId);
    }

    private String forcedRole(String[] userRoles) {
        if (!mfaConfig.isForceAdminMfa() || userRoles == null) return null;
        for (String userRole : userRoles) {
            for (String forcedRole : mfaConfig.getForcedRoles()) {
                if (forcedRole.equalsIgnoreCase(userRole)) return userRole;
            }
        }
        return null;
    }

    @Transactional
    public MfaSetupResponse setupMfa(UUID userId, String username) {
        Optional<MfaSecret> existingSecret = mfaSecretRepository.findByUserId(userId);

        if (existingSecret.isPresent() && existingSecret.get().getEnabled()) {
            throw new IllegalStateException("MFA ya está habilitado para este usuario");
        }

        String secretKey = generateTotpSecret();
        String backupCodes = MfaSecret.generateBackupCodes();

        MfaSecret mfaSecret = existingSecret.orElse(MfaSecret.builder()
            .userId(userId)
            .username(username)
            .build());

        mfaSecret.setSecretKey(secretKey);
        mfaSecret.setBackupCodes(backupCodes);
        mfaSecret.setEnabled(false);
        mfaSecret.setFailedAttempts(0);
        mfaSecret.setLockedUntil(null);

        mfaSecretRepository.save(mfaSecret);

        MfaAccountLabel.Label label = accountLabel.of(userId, username);
        String qrCodeUrl = generateQrCodeUrl(secretKey, label);
        log.info("MFA setup iniciado para usuario: {}", username);

        return new MfaSetupResponse(secretKey, qrCodeUrl, backupCodes.split(","), label.issuer(), label.account());
    }

    @Transactional
    public boolean verifyAndEnableMfa(UUID userId, String verificationCode) {
        Optional<MfaSecret> mfaSecretOpt = mfaSecretRepository.findByUserId(userId);

        if (mfaSecretOpt.isEmpty() || mfaSecretOpt.get().getEnabled()) return false;

        MfaSecret mfaSecret = mfaSecretOpt.get();

        if (verifyTotpCode(mfaSecret.getSecretKey(), verificationCode)) {
            mfaSecret.enable();
            mfaSecretRepository.save(mfaSecret);
            log.info("MFA habilitado para usuario: {}", mfaSecret.getUsername());
            return true;
        }

        return false;
    }

    @Transactional
    public boolean verifyMfaCode(UUID userId, String code, String deviceFingerprint,
                                  String ipAddress, String userAgent) {
        Optional<MfaSecret> mfaSecretOpt = mfaSecretRepository.findByUserId(userId);

        if (mfaSecretOpt.isEmpty() || !mfaSecretOpt.get().isActive()) return false;

        MfaSecret mfaSecret = mfaSecretOpt.get();

        if (mfaSecret.isLocked()) {
            securityAuditService.logSecurityEvent(
                SecurityAuditService.SecurityEvent.SUSPICIOUS_ACTIVITY,
                userId, ipAddress, userAgent,
                Map.of("action", "MFA_BLOCKED", "minutes_remaining", mfaSecret.getMinutesUntilUnlock()));
            return false;
        }

        boolean codeValid = false;

        if (verifyTotpCode(mfaSecret.getSecretKey(), code)) {
            codeValid = true;
        } else if (mfaSecret.useBackupCode(code)) {
            codeValid = true;
            log.warn("Código de respaldo usado para usuario: {}", mfaSecret.getUsername());
            securityAuditService.logSecurityEvent(
                SecurityAuditService.SecurityEvent.SUSPICIOUS_ACTIVITY,
                userId, ipAddress, userAgent,
                Map.of("action", "BACKUP_CODE_USED", "remaining_codes", mfaSecret.getRemainingBackupCodes()));
        }

        if (codeValid) {
            mfaSecret.recordSuccessfulUse();
            mfaSecretRepository.save(mfaSecret);
            manageTrustedDevice(userId, deviceFingerprint, ipAddress, userAgent, true);
            return true;
        } else {
            mfaSecret.recordFailedAttempt(maxMfaFailedAttempts, mfaLockoutMinutes);
            mfaSecretRepository.save(mfaSecret);
            manageTrustedDevice(userId, deviceFingerprint, ipAddress, userAgent, false);
            return false;
        }
    }

    @Transactional
    public boolean disableMfa(UUID userId, String reason) {
        int updated = mfaSecretRepository.disableMfa(userId);

        if (updated > 0) {
            trustedDeviceRepository.findTrustedDevicesByUserId(userId, LocalDateTime.now())
                .forEach(device -> {
                    device.untrust();
                    trustedDeviceRepository.save(device);
                });

            securityAuditService.logSecurityEvent(
                SecurityAuditService.SecurityEvent.SUSPICIOUS_ACTIVITY,
                userId, "system", "admin_action",
                Map.of("action", "MFA_DISABLED", "reason", reason));

            log.info("MFA deshabilitado para usuario: {}", userId);
            return true;
        }
        return false;
    }

    @Transactional
    public String[] regenerateBackupCodes(UUID userId) {
        Optional<MfaSecret> mfaSecretOpt = mfaSecretRepository.findByUserId(userId);

        if (mfaSecretOpt.isEmpty() || !mfaSecretOpt.get().getEnabled()) {
            throw new IllegalStateException("MFA no está habilitado para este usuario");
        }

        MfaSecret mfaSecret = mfaSecretOpt.get();
        String newBackupCodes = MfaSecret.generateBackupCodes();
        mfaSecret.setBackupCodes(newBackupCodes);
        mfaSecretRepository.save(mfaSecret);

        log.info("Códigos de respaldo regenerados para usuario: {}", mfaSecret.getUsername());
        return newBackupCodes.split(",");
    }

    private void manageTrustedDevice(UUID userId, String deviceFingerprint, String ipAddress,
                                      String userAgent, boolean successful) {
        if (deviceFingerprint == null) return;

        TrustedDevice device = trustedDeviceRepository
            .findByUserIdAndDeviceFingerprint(userId, deviceFingerprint)
            .orElse(TrustedDevice.builder()
                .userId(userId)
                .deviceFingerprint(deviceFingerprint)
                .ipAddress(ipAddress)
                .userAgent(userAgent)
                .firstLoginAt(LocalDateTime.now())
                .lastLoginAt(LocalDateTime.now())
                .loginCount(0)
                .riskScore(0)
                .build());

        if (successful) {
            device.recordSuccessfulLogin();
            if (device.getLoginCount() >= 3 && !device.getTrusted()) {
                device.trust(30);
            }
        } else {
            device.recordSuspiciousActivity(10);
        }

        trustedDeviceRepository.save(device);
    }

    private static final String BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    /**
     * Secreto TOTP en Base32 (RFC 4648, sin padding), el formato que esperan las apps
     * autenticadoras (Google Authenticator, Authy, 1Password...) en la URL otpauth://.
     * 20 bytes = 160 bits, tamaño recomendado por RFC 4226 para HMAC-SHA1.
     */
    private String generateTotpSecret() {
        byte[] secretBytes = new byte[20];
        new java.security.SecureRandom().nextBytes(secretBytes);
        return base32Encode(secretBytes);
    }

    static String base32Encode(byte[] data) {
        StringBuilder out = new StringBuilder((data.length * 8 + 4) / 5);
        int buffer = 0;
        int bits = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xFF);
            bits += 8;
            while (bits >= 5) {
                out.append(BASE32_ALPHABET.charAt((buffer >> (bits - 5)) & 0x1F));
                bits -= 5;
            }
        }
        if (bits > 0) {
            out.append(BASE32_ALPHABET.charAt((buffer << (5 - bits)) & 0x1F));
        }
        return out.toString();
    }

    static byte[] base32Decode(String encoded) {
        String clean = encoded.replace("=", "").replace(" ", "").toUpperCase();
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int buffer = 0;
        int bits = 0;
        for (char c : clean.toCharArray()) {
            int value = BASE32_ALPHABET.indexOf(c);
            if (value < 0) throw new IllegalArgumentException("Carácter Base32 inválido");
            buffer = (buffer << 5) | value;
            bits += 5;
            if (bits >= 8) {
                out.write((buffer >> (bits - 8)) & 0xFF);
                bits -= 8;
            }
        }
        return out.toByteArray();
    }

    /** Secretos nuevos: Base32. Secretos legacy (anteriores a la corrección): Base64 sin padding. */
    private static byte[] decodeSecret(String secret) {
        if (secret.matches("[A-Z2-7]+")) {
            return base32Decode(secret);
        }
        return Base64.getDecoder().decode(secret);
    }

    private boolean verifyTotpCode(String secret, String code) {
        if (secret == null || code == null || code.length() != 6) return false;
        try {
            long timeIndex = System.currentTimeMillis() / 1000 / timeStepSeconds;
            for (int i = -windowSize; i <= windowSize; i++) {
                if (generateTotpCode(secret, timeIndex + i).equals(code)) return true;
            }
            return false;
        } catch (Exception e) {
            log.error("Error verificando código TOTP: {}", e.getMessage());
            return false;
        }
    }

    private String generateTotpCode(String secret, long timeIndex) throws NoSuchAlgorithmException, InvalidKeyException {
        byte[] key = decodeSecret(secret);
        byte[] timeBytes = java.nio.ByteBuffer.allocate(8).putLong(timeIndex).array();

        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA1");
        mac.init(new javax.crypto.spec.SecretKeySpec(key, "HmacSHA1"));
        byte[] hash = mac.doFinal(timeBytes);

        int offset = hash[hash.length - 1] & 0xF;
        int code = ((hash[offset] & 0x7F) << 24) |
                   ((hash[offset + 1] & 0xFF) << 16) |
                   ((hash[offset + 2] & 0xFF) << 8) |
                   (hash[offset + 3] & 0xFF);

        return String.format("%06d", code % 1000000);
    }

    private String generateQrCodeUrl(String secret, MfaAccountLabel.Label label) {
        String issuer = UriUtils.encode(label.issuer(), StandardCharsets.UTF_8);
        String account = UriUtils.encode(label.account(), StandardCharsets.UTF_8);
        return String.format("otpauth://totp/%s:%s?secret=%s&issuer=%s&algorithm=SHA1&digits=6&period=%d",
                             issuer, account, secret, issuer, timeStepSeconds);
    }

    public Optional<MfaInfo> getMfaInfo(UUID userId) {
        return mfaSecretRepository.findByUserId(userId).map(secret ->
            new MfaInfo(secret.getEnabled(), secret.getEnrolledAt(), secret.getLastUsedAt(),
                        secret.getRemainingBackupCodes(), secret.isLocked(), secret.getMinutesUntilUnlock()));
    }

    public record MfaSetupResponse(String secretKey, String qrCodeUrl, String[] backupCodes,
                                   String issuer, String account) {}

    public record MfaRequirementStatus(boolean required, String reason, boolean forcedByRole, String forcedRole) {
        public boolean isRequired() { return required; }
    }

    public record MfaInfo(boolean enabled, LocalDateTime enrolledAt, LocalDateTime lastUsedAt,
                          int remainingBackupCodes, boolean locked, long minutesUntilUnlock) {}
}
