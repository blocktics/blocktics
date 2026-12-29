package io.blocktics.auth.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.regex.Pattern;

@Service
public class PasswordPolicyService {

    private static final Logger log = LoggerFactory.getLogger(PasswordPolicyService.class);

    @Value("${password.policy.min-length:12}")
    private int minLength;

    @Value("${password.policy.require-uppercase:true}")
    private boolean requireUppercase;

    @Value("${password.policy.require-lowercase:true}")
    private boolean requireLowercase;

    @Value("${password.policy.require-numbers:true}")
    private boolean requireNumbers;

    @Value("${password.policy.require-special-chars:true}")
    private boolean requireSpecialChars;

    @Value("${password.policy.max-consecutive-chars:3}")
    private int maxConsecutiveChars;

    @Value("${password.policy.check-common-passwords:true}")
    private boolean checkCommonPasswords;

    private static final String[] COMMON_PASSWORDS = {
        "password", "123456", "123456789", "guest", "qwerty", "password123",
        "admin", "letmein", "welcome", "monkey", "1234567890", "password1",
        "qwerty123", "welcome123", "admin123", "root", "user", "login"
    };

    private static final Pattern SPECIAL_CHARS_PATTERN = Pattern.compile(".*[!@#$%^&*()_+\\-=\\[\\]{}|;:,.<>?].*");

    public void validatePassword(String password) throws PasswordValidationException {
        if (password == null || password.trim().isEmpty()) {
            throw new PasswordValidationException("La contraseña no puede estar vacía");
        }

        String pwd = password.trim();

        if (pwd.length() < minLength) {
            throw new PasswordValidationException(
                String.format("La contraseña debe tener al menos %d caracteres", minLength));
        }

        validateComplexity(pwd);

        if (hasTooManyConsecutiveChars(pwd)) {
            throw new PasswordValidationException(
                String.format("La contraseña no puede tener más de %d caracteres consecutivos del mismo tipo", maxConsecutiveChars));
        }

        if (checkCommonPasswords && isCommonPassword(pwd)) {
            throw new PasswordValidationException("La contraseña es demasiado común. Use una contraseña más fuerte");
        }

        if (hasWeakPatterns(pwd)) {
            throw new PasswordValidationException("La contraseña contiene patrones débiles");
        }

        log.debug("Contraseña validada correctamente");
    }

    private void validateComplexity(String password) throws PasswordValidationException {
        if (requireUppercase && !password.matches(".*[A-Z].*")) {
            throw new PasswordValidationException("La contraseña debe contener al menos una letra mayúscula");
        }
        if (requireLowercase && !password.matches(".*[a-z].*")) {
            throw new PasswordValidationException("La contraseña debe contener al menos una letra minúscula");
        }
        if (requireNumbers && !password.matches(".*\\d.*")) {
            throw new PasswordValidationException("La contraseña debe contener al menos un número");
        }
        if (requireSpecialChars && !SPECIAL_CHARS_PATTERN.matcher(password).matches()) {
            throw new PasswordValidationException("La contraseña debe contener al menos un carácter especial (!@#$%^&*...)");
        }
    }

    private boolean hasTooManyConsecutiveChars(String password) {
        int consecutive = 1;
        for (int i = 1; i < password.length(); i++) {
            if (password.charAt(i) == password.charAt(i - 1)) {
                consecutive++;
                if (consecutive > maxConsecutiveChars) return true;
            } else {
                consecutive = 1;
            }
        }
        return false;
    }

    private boolean isCommonPassword(String password) {
        String lower = password.toLowerCase();
        for (String common : COMMON_PASSWORDS) {
            if (lower.equals(common)) return true;
        }
        return false;
    }

    private boolean hasWeakPatterns(String password) {
        return password.matches(".*123.*") ||
               password.matches(".*abc.*") ||
               password.matches(".*qwe.*") ||
               password.equalsIgnoreCase(password.replaceAll("\\d", "")) ||
               password.matches("\\d+") ||
               (password.length() > 20 && password.matches(".*(.)\\1{4,}.*"));
    }

    public int calculatePasswordStrength(String password) {
        if (password == null || password.trim().isEmpty()) return 0;

        int score = 0;
        String pwd = password.trim();

        if (pwd.length() >= minLength) score += 25;
        else if (pwd.length() >= 8) score += 15;
        else if (pwd.length() >= 6) score += 5;

        if (pwd.matches(".*[A-Z].*")) score += 15;
        if (pwd.matches(".*[a-z].*")) score += 15;
        if (pwd.matches(".*\\d.*")) score += 15;
        if (SPECIAL_CHARS_PATTERN.matcher(pwd).matches()) score += 15;

        if (isCommonPassword(pwd)) score -= 30;
        if (hasWeakPatterns(pwd)) score -= 20;
        if (hasTooManyConsecutiveChars(pwd)) score -= 10;

        return Math.max(0, Math.min(100, score));
    }

    public String[] generateImprovementSuggestions(String password) {
        return new String[]{
            "Use al menos " + minLength + " caracteres",
            "Incluya mayúsculas, minúsculas, números y caracteres especiales",
            "Evite contraseñas comunes como 'password' o '123456'",
            "No use patrones predecibles como 'abc' o '123'"
        };
    }

    public int getMinLength() { return minLength; }
    public boolean isRequireUppercase() { return requireUppercase; }
    public boolean isRequireLowercase() { return requireLowercase; }
    public boolean isRequireNumbers() { return requireNumbers; }
    public boolean isRequireSpecialChars() { return requireSpecialChars; }

    public static class PasswordValidationException extends Exception {
        public PasswordValidationException(String message) {
            super(message);
        }
    }
}
