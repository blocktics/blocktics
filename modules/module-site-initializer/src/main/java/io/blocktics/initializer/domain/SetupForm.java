package io.blocktics.initializer.domain;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Datos recolectados durante el wizard de primer arranque.
 * Se construye paso a paso (pasos 1–3) y se persiste al confirmar.
 */
public class SetupForm {

    // ── Paso 1: Información del sitio ───────────────────────────────────────

    @NotBlank(message = "El nombre del sitio es obligatorio")
    @Size(min = 2, max = 100)
    private String siteName;

    @NotBlank(message = "El nombre de la organización es obligatorio")
    @Size(min = 2, max = 100)
    private String organizationName;

    @NotBlank(message = "El dominio es obligatorio")
    @Pattern(regexp = "^[a-z0-9][a-z0-9\\-\\.]{1,61}[a-z0-9]$",
             message = "El dominio debe ser una URL válida en minúsculas")
    private String domain;

    @Size(max = 1000, message = "Máximo 1000 caracteres")
    private String description;

    private String locale = "es-CO";

    private String timezone = "America/Bogota";

    // ── Paso 2: Cuenta administrador ────────────────────────────────────────

    @NotBlank(message = "El nombre de usuario es obligatorio")
    @Size(min = 3, max = 50)
    @Pattern(regexp = "^[a-zA-Z0-9_\\-]+$", message = "Solo letras, números, guión o guión bajo")
    private String adminUsername;

    @NotBlank(message = "El email es obligatorio")
    @Email(message = "Email inválido")
    private String adminEmail;

    @NotBlank(message = "La contraseña es obligatoria")
    @Size(min = 12, message = "Mínimo 12 caracteres (RULE-PASS-001)")
    private String adminPassword;

    @NotBlank(message = "La confirmación de contraseña es obligatoria")
    private String adminPasswordConfirm;

    /** Hash que conserva el asistente entre pasos, para no dejar la contraseña en claro en la sesión. */
    private String encodedAdminPassword;

    // ── Paso 3: Opciones ────────────────────────────────────────────────────

    private boolean loadDemoData = false;

    private boolean installCms = true;

    private boolean installCatalog = false;

    private String blueprintId;

    private List<String> selectedApps = new ArrayList<>();

    // ── Getters / Setters ───────────────────────────────────────────────────

    public String getSiteName() { return siteName; }
    public void setSiteName(String siteName) { this.siteName = siteName; }

    public String getOrganizationName() { return organizationName; }
    public void setOrganizationName(String organizationName) { this.organizationName = organizationName; }

    public String getDomain() { return domain; }
    public void setDomain(String domain) { this.domain = domain; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getLocale() { return locale; }
    public void setLocale(String locale) { this.locale = locale; }

    public String getTimezone() { return timezone; }
    public void setTimezone(String timezone) { this.timezone = timezone; }

    public String getAdminUsername() { return adminUsername; }
    public void setAdminUsername(String adminUsername) { this.adminUsername = adminUsername; }

    public String getAdminEmail() { return adminEmail; }
    public void setAdminEmail(String adminEmail) { this.adminEmail = adminEmail; }

    public String getAdminPassword() { return adminPassword; }
    public void setAdminPassword(String adminPassword) { this.adminPassword = adminPassword; }

    public String getAdminPasswordConfirm() { return adminPasswordConfirm; }
    public void setAdminPasswordConfirm(String adminPasswordConfirm) { this.adminPasswordConfirm = adminPasswordConfirm; }

    public boolean isLoadDemoData() { return loadDemoData; }
    public void setLoadDemoData(boolean loadDemoData) { this.loadDemoData = loadDemoData; }

    public boolean isInstallCms() { return installCms; }
    public void setInstallCms(boolean installCms) { this.installCms = installCms; }

    public boolean isInstallCatalog() { return installCatalog; }
    public void setInstallCatalog(boolean installCatalog) { this.installCatalog = installCatalog; }

    public String getBlueprintId() { return blueprintId; }
    public void setBlueprintId(String blueprintId) { this.blueprintId = blueprintId; }

    public List<String> getSelectedApps() { return selectedApps; }
    public void setSelectedApps(List<String> selectedApps) {
        this.selectedApps = selectedApps != null ? new ArrayList<>(selectedApps) : new ArrayList<>();
    }

    /**
     * Resuelve los nombres técnicos de las apps a instalar combinando
     * {@code selectedApps} con los toggles clásicos del wizard.
     */
    public List<String> resolveAppsToInstall() {
        Set<String> apps = new LinkedHashSet<>();
        if (selectedApps != null) {
            selectedApps.stream()
                    .filter(a -> a != null && !a.isBlank())
                    .map(String::trim)
                    .forEach(apps::add);
        }
        if (installCms) {
            apps.add("cms");
        }
        if (installCatalog) {
            apps.add("catalog");
        }
        return List.copyOf(apps);
    }

    public String getEncodedAdminPassword() { return encodedAdminPassword; }

    /** No es un setter a propósito: no se puede enviar desde el formulario web. */
    public void useEncodedAdminPassword(String hash) { this.encodedAdminPassword = hash; }

    public boolean passwordsMatch() {
        return adminPassword != null && adminPassword.equals(adminPasswordConfirm);
    }
}
