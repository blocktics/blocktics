package io.blocktics.backup.crypto;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BackupCryptoTest {

    @Test
    void encryptAndDecryptRoundTripWithPassphrase() {
        byte[] plaintext = "BlockTics backup payload — UTF-8 áéíóú".getBytes(StandardCharsets.UTF_8);
        char[] passphrase = "Mi-Passphrase-Muy-Segura-2026!".toCharArray();

        byte[] encrypted = BackupCrypto.encrypt(plaintext, passphrase, BackupCrypto.KeyMode.PASSPHRASE);

        assertThat(encrypted.length).isGreaterThan(BackupCrypto.HEADER_LENGTH + plaintext.length);
        assertThat(new String(encrypted, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("BTBK");
        assertThat(encrypted[4]).isEqualTo(BackupCrypto.VERSION);
        assertThat(encrypted[6]).isEqualTo(BackupCrypto.KeyMode.PASSPHRASE.code());

        byte[] decrypted = BackupCrypto.decrypt(encrypted, passphrase);
        assertThat(decrypted).isEqualTo(plaintext);
    }

    @Test
    void decryptFailsWithWrongPassphrase() {
        byte[] encrypted = BackupCrypto.encrypt(
                "secreto".getBytes(StandardCharsets.UTF_8),
                "passphrase-correcta-123".toCharArray(),
                BackupCrypto.KeyMode.PASSPHRASE
        );

        assertThatThrownBy(() -> BackupCrypto.decrypt(encrypted, "passphrase-incorrecta-999".toCharArray()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("descifrar");
    }

    @Test
    void decryptFailsWhenHeaderOrCiphertextIsTampered() {
        char[] key = "llave-maestra-instancia-2026".toCharArray();
        byte[] encrypted = BackupCrypto.encrypt(
                "datos importantes".getBytes(StandardCharsets.UTF_8),
                key,
                BackupCrypto.KeyMode.INSTANCE_KEY
        );

        // Alterar byte de cabecera (AAD)
        byte[] tamperedHeader = encrypted.clone();
        tamperedHeader[6] = BackupCrypto.KeyMode.PASSPHRASE.code();
        assertThatThrownBy(() -> BackupCrypto.decrypt(tamperedHeader, key))
                .isInstanceOf(IllegalArgumentException.class);

        // Alterar byte de ciphertext
        byte[] tamperedBody = encrypted.clone();
        tamperedBody[tamperedBody.length - 1] ^= 0x01;
        assertThatThrownBy(() -> BackupCrypto.decrypt(tamperedBody, key))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
