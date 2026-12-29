package io.blocktics.backup.crypto;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HexFormat;

/**
 * Cifrado autenticado AES-256-GCM para paquetes de respaldo {@code .btbak.enc} (ADR-0060).
 *
 * <p>Formato binario de cabecera fija (35 bytes, usados como AAD en GCM):</p>
 * <pre>
 * [0..3]   magic   = "BTBK" (4 bytes)
 * [4]      version = 0x01
 * [5]      kdfId   = 0x01 (PBKDF2WithHmacSHA256, 600_000 iteraciones, 256 bits)
 * [6]      keyMode = 0x01 (PASSPHRASE) | 0x02 (INSTANCE_KEY)
 * [7..22]  salt    = 16 bytes aleatorios
 * [23..34] iv      = 12 bytes aleatorios
 * [35..]   ciphertext || gcmAuthTag (128 bits)
 * </pre>
 */
public final class BackupCrypto {

    public static final byte[] MAGIC = "BTBK".getBytes(StandardCharsets.US_ASCII);
    public static final byte VERSION = 0x01;
    public static final byte KDF_PBKDF2_SHA256 = 0x01;
    public static final int PBKDF2_ITERATIONS = 600_000;
    public static final int KEY_BITS = 256;
    public static final int SALT_LENGTH = 16;
    public static final int IV_LENGTH = 12;
    public static final int GCM_TAG_BITS = 128;
    public static final int HEADER_LENGTH = 4 + 1 + 1 + 1 + SALT_LENGTH + IV_LENGTH; // 35 bytes

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    public enum KeyMode {
        PASSPHRASE((byte) 0x01),
        INSTANCE_KEY((byte) 0x02);

        private final byte code;

        KeyMode(byte code) {
            this.code = code;
        }

        public byte code() {
            return code;
        }

        public static KeyMode fromCode(byte code) {
            for (KeyMode mode : values()) {
                if (mode.code == code) {
                    return mode;
                }
            }
            throw new IllegalArgumentException("Modo de llave desconocido en cabecera .btbak.enc: " + code);
        }
    }

    private BackupCrypto() {}

    public static byte[] encrypt(byte[] plaintext, char[] secret, KeyMode keyMode) {
        if (plaintext == null) {
            throw new IllegalArgumentException("El contenido a cifrar no puede ser nulo.");
        }
        if (secret == null || secret.length == 0) {
            throw new IllegalArgumentException("La clave de cifrado es obligatoria.");
        }
        byte[] salt = new byte[SALT_LENGTH];
        byte[] iv = new byte[IV_LENGTH];
        SECURE_RANDOM.nextBytes(salt);
        SECURE_RANDOM.nextBytes(iv);

        byte[] header = buildHeader(keyMode, salt, iv);
        byte[] derivedKey = null;
        try {
            derivedKey = deriveKey(secret, salt);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(derivedKey, "AES"), new GCMParameterSpec(GCM_TAG_BITS, iv));
            cipher.updateAAD(header);
            byte[] cipherText = cipher.doFinal(plaintext);

            byte[] output = new byte[HEADER_LENGTH + cipherText.length];
            System.arraycopy(header, 0, output, 0, HEADER_LENGTH);
            System.arraycopy(cipherText, 0, output, HEADER_LENGTH, cipherText.length);
            return output;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Error cifrando el paquete de respaldo", e);
        } finally {
            if (derivedKey != null) {
                Arrays.fill(derivedKey, (byte) 0);
            }
        }
    }

    public static byte[] decrypt(byte[] encrypted, char[] secret) {
        if (encrypted == null || encrypted.length <= HEADER_LENGTH + (GCM_TAG_BITS / 8)) {
            throw new IllegalArgumentException("Archivo .btbak.enc truncado o inválido.");
        }
        if (secret == null || secret.length == 0) {
            throw new IllegalArgumentException("La clave de descifrado es obligatoria.");
        }
        for (int i = 0; i < MAGIC.length; i++) {
            if (encrypted[i] != MAGIC[i]) {
                throw new IllegalArgumentException("Cabecera mágica inválida: el archivo no es un respaldo BlockTics (.btbak.enc).");
            }
        }
        if (encrypted[4] != VERSION) {
            throw new IllegalArgumentException("Versión de contenedor no soportada: " + encrypted[4]);
        }
        if (encrypted[5] != KDF_PBKDF2_SHA256) {
            throw new IllegalArgumentException("KDF no soportado: " + encrypted[5]);
        }
        KeyMode.fromCode(encrypted[6]);

        byte[] header = Arrays.copyOfRange(encrypted, 0, HEADER_LENGTH);
        byte[] salt = Arrays.copyOfRange(encrypted, 7, 7 + SALT_LENGTH);
        byte[] iv = Arrays.copyOfRange(encrypted, 7 + SALT_LENGTH, HEADER_LENGTH);

        byte[] derivedKey = null;
        try {
            derivedKey = deriveKey(secret, salt);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(derivedKey, "AES"), new GCMParameterSpec(GCM_TAG_BITS, iv));
            cipher.updateAAD(header);
            return cipher.doFinal(encrypted, HEADER_LENGTH, encrypted.length - HEADER_LENGTH);
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("No se pudo descifrar el respaldo: clave incorrecta o archivo alterado.", e);
        } finally {
            if (derivedKey != null) {
                Arrays.fill(derivedKey, (byte) 0);
            }
        }
    }

    public static KeyMode readKeyMode(byte[] encrypted) {
        if (encrypted == null || encrypted.length < HEADER_LENGTH) {
            throw new IllegalArgumentException("Archivo .btbak.enc truncado o inválido.");
        }
        for (int i = 0; i < MAGIC.length; i++) {
            if (encrypted[i] != MAGIC[i]) {
                throw new IllegalArgumentException("Cabecera mágica inválida: el archivo no es un respaldo BlockTics (.btbak.enc).");
            }
        }
        if (encrypted[4] != VERSION) {
            throw new IllegalArgumentException("Versión de contenedor no soportada: " + encrypted[4]);
        }
        return KeyMode.fromCode(encrypted[6]);
    }

    public static String sha256Hex(byte[] data) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(data));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 no disponible en JVM", e);
        }
    }

    private static byte[] buildHeader(KeyMode keyMode, byte[] salt, byte[] iv) {
        byte[] header = new byte[HEADER_LENGTH];
        System.arraycopy(MAGIC, 0, header, 0, MAGIC.length);
        header[4] = VERSION;
        header[5] = KDF_PBKDF2_SHA256;
        header[6] = keyMode.code();
        System.arraycopy(salt, 0, header, 7, SALT_LENGTH);
        System.arraycopy(iv, 0, header, 7 + SALT_LENGTH, IV_LENGTH);
        return header;
    }

    private static byte[] deriveKey(char[] secret, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(secret, salt, PBKDF2_ITERATIONS, KEY_BITS);
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return factory.generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }
}
