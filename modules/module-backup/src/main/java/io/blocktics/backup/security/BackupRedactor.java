package io.blocktics.backup.security;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Política estándar de detección y redacción de secretos en configuraciones exportadas (ADR-0060 §3.2).
 */
public final class BackupRedactor {

    public static final String REDACTED_PLACEHOLDER = "__REDACTED__";

    private static final Pattern SENSITIVE_KEY_PATTERN = Pattern.compile(
            "(?i)(^|[_.:-])(secret|password|passwd|pwd|token|api[_-]?key|access[_-]?key|private[_-]?key|client[_-]?secret|webhook[_-]?secret|credential|auth[_-]?key|signing[_-]?key|master[_-]?key|encryption[_-]?key|totp|mfa)($|[_.:-])"
    );

    private BackupRedactor() {}

    /**
     * Retorna {@code true} si el nombre de la clave sugiere un secreto o credencial que nunca debe exportarse en claro.
     */
    public static boolean isSensitiveKey(String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        String normalized = key.trim().toLowerCase(Locale.ROOT);
        return SENSITIVE_KEY_PATTERN.matcher(normalized).find();
    }

    public static String sanitizeValue(String key, String value) {
        if (value == null) {
            return null;
        }
        return isSensitiveKey(key) ? REDACTED_PLACEHOLDER : value;
    }
}
