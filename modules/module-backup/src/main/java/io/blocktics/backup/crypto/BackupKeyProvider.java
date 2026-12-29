package io.blocktics.backup.crypto;

import io.blocktics.backup.config.BackupProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Resuelve la llave maestra de respaldos programados desde {@code BLOCKTICS_BACKUP_KEY_FILE}
 * o {@code BLOCKTICS_BACKUP_KEY}. Nunca almacena ni loggea la llave.
 */
@Component
public class BackupKeyProvider {

    private final BackupProperties properties;

    public BackupKeyProvider(BackupProperties properties) {
        this.properties = properties;
    }

    public boolean isInstanceKeyConfigured() {
        return resolveInstanceKey().isPresent();
    }

    public char[] requireInstanceKey() {
        return resolveInstanceKey().orElseThrow(() -> new IllegalStateException(
                "La llave de respaldos programados no está configurada. " +
                "Defina BLOCKTICS_BACKUP_KEY_FILE (o blocktics.backup.key-file) o utilice una passphrase manual."));
    }

    public Optional<char[]> resolveInstanceKey() {
        String keyFile = properties.getKeyFile();
        if (keyFile != null && !keyFile.isBlank()) {
            Path path = Path.of(keyFile.trim());
            if (Files.isRegularFile(path)) {
                try {
                    String content = Files.readString(path, StandardCharsets.UTF_8).trim();
                    if (!content.isBlank()) {
                        return Optional.of(content.toCharArray());
                    }
                } catch (IOException e) {
                    throw new IllegalStateException("No se pudo leer el archivo de llave de respaldo.", e);
                }
            }
        }
        String keyEnv = properties.getKey();
        if (keyEnv != null && !keyEnv.isBlank()) {
            return Optional.of(keyEnv.trim().toCharArray());
        }
        return Optional.empty();
    }
}
