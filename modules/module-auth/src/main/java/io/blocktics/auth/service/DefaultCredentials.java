package io.blocktics.auth.service;

import io.blocktics.auth.domain.User;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Map;
import java.util.Set;

/**
 * Credenciales con las que las migraciones V13 y V25 (en cualquiera de sus versiones), el seed de desarrollo y la
 * plantilla de workspaces crean las cuentas base. Están en el repositorio o en su historial, así que no protegen nada: fuera de desarrollo una cuenta no puede usarlas (RULE-USER-004).
 */
public final class DefaultCredentials {

    static final String ADMIN_PASSWORD = "AdminSecure2024!";
    static final String EDITOR_PASSWORD = "EditorSecure2024!";
    static final String VIEWER_PASSWORD = "ViewerSecure2024!";

    /** Incluye las de la primera versión de V13 y la de ejemplo que traía {@code workspace-template/.env.example}. */
    private static final Map<String, Set<String>> PUBLISHED_PASSWORDS = Map.of(
        "admin", Set.of(ADMIN_PASSWORD, "Admin1234!", "CambiaEstaClave!2026"),
        "superadmin", Set.of(ADMIN_PASSWORD, "BlockTics#2025"),
        "editor", Set.of(EDITOR_PASSWORD, "Editor1234!"),
        "viewer", Set.of(VIEWER_PASSWORD, "Viewer1234!"),
        "guest", Set.of("Guest1234!"));

    /** Hashes de relleno de V13: no corresponden a ninguna contraseña conocida, nadie puede entrar con ellos. */
    private static final Set<String> PLACEHOLDER_HASHES = Set.of(
        "$2a$12$jQ9J9lR2Q0mG4ZpY8rG8eu3Cq6I2R5k0a8Z7m1B4c6d9e2f5g8h1i",
        "$2a$12$a1B2c3D4e5F6g7H8i9J0ku1A2B3C4D5E6F7G8H9I0J1K2L3M4N5O6",
        "$2a$12$z9Y8x7W6v5U4t3S2r1Q0pu9Z8Y7X6W5V4U3T2S1R0Q9P8O7N6M5L4",
        "$2a$12$k1L2m3N4o5P6q7R8s9T0vu1K2L3M4N5O6P7Q8R9S0T1U2V3W4X5Y6",
        "$2a$12$m9N8o7P6q5R4s3T2u1V0xu9M8N7O6P5Q4R3S2T1U0V9W8X7Y6Z5A4");

    /** Usuarios que crean las migraciones V11 y V13. */
    public static final Set<String> USERNAMES = Set.of("admin", "superadmin", "editor", "viewer", "guest");

    private DefaultCredentials() {
    }

    /** La cuenta conserva la contraseña de relleno o la publicada en el repositorio. */
    public static boolean isUsedBy(User user, PasswordEncoder encoder) {
        return hasPlaceholder(user) || hasPublishedPassword(user, encoder);
    }

    /** Cuenta sembrada por las migraciones que nunca tuvo una contraseña utilizable. */
    public static boolean hasPlaceholder(User user) {
        return USERNAMES.contains(user.getUsername()) && user.getPasswordHash() != null
            && PLACEHOLDER_HASHES.contains(user.getPasswordHash());
    }

    /** La contraseña figura en el repositorio para alguna cuenta: nadie debería elegirla como nueva. */
    public static boolean isPublished(String password) {
        return PUBLISHED_PASSWORDS.values().stream().anyMatch(passwords -> passwords.contains(password));
    }

    static boolean hasPublishedPassword(User user, PasswordEncoder encoder) {
        return user.getPasswordHash() != null && PUBLISHED_PASSWORDS.getOrDefault(user.getUsername(), Set.of()).stream()
            .anyMatch(published -> encoder.matches(published, user.getPasswordHash()));
    }
}
