package io.blocktics.backup.web;

import io.blocktics.backup.config.BackupProperties;
import io.blocktics.backup.crypto.BackupKeyProvider;
import io.blocktics.backup.domain.BackupPolicy;
import io.blocktics.backup.domain.BackupSnapshot;
import io.blocktics.backup.service.BackupAuditService;
import io.blocktics.backup.service.BackupOrchestratorService;
import io.blocktics.backup.service.BackupRequestDto;
import io.blocktics.backup.service.BackupRestoreService;
import io.blocktics.backup.service.RestoreSummaryDto;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.SiteContextProvider;
import io.blocktics.platform.api.SiteSummary;
import io.blocktics.platform.backup.BackupCategory;
import io.blocktics.platform.backup.BackupScope;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Panel de Control → Respaldos (ADR-0060).
 */
@Controller
@RequestMapping("/admin/backups")
public class BackupAdminController {

    private final BackupOrchestratorService orchestrator;
    private final BackupRestoreService restoreService;
    private final BackupAuditService auditService;
    private final BackupKeyProvider keyProvider;
    private final BackupProperties properties;
    private final PlatformAPI platformAPI;
    private final SiteContextProvider siteContextProvider;

    public BackupAdminController(
            BackupOrchestratorService orchestrator,
            BackupRestoreService restoreService,
            BackupAuditService auditService,
            BackupKeyProvider keyProvider,
            BackupProperties properties,
            PlatformAPI platformAPI,
            ObjectProvider<SiteContextProvider> siteContextProvider
    ) {
        this.orchestrator = orchestrator;
        this.restoreService = restoreService;
        this.auditService = auditService;
        this.keyProvider = keyProvider;
        this.properties = properties;
        this.platformAPI = platformAPI;
        this.siteContextProvider = siteContextProvider.getIfAvailable();
    }

    @GetMapping
    @PreAuthorize("@access.can('backup:snapshots:read')")
    public String index(Model model) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        List<BackupSnapshot> snapshots = orchestrator.listSnapshots(instanceId);
        List<SiteSummary> sites = siteContextProvider != null
                ? siteContextProvider.findSitesForInstance(instanceId)
                : List.of();
        BackupPolicy policy = orchestrator.getOrDefaultPolicy(instanceId);

        model.addAttribute("pageTitle", "Respaldos");
        model.addAttribute("contributors", orchestrator.listContributors());
        model.addAttribute("snapshots", snapshots);
        model.addAttribute("hasRunningSnapshots", snapshots.stream().anyMatch(BackupSnapshot::isRunning));
        model.addAttribute("sites", sites);
        model.addAttribute("policy", policy);
        model.addAttribute("auditEvents", auditService.listRecent(instanceId));
        model.addAttribute("instanceKeyConfigured", keyProvider.isInstanceKeyConfigured());
        model.addAttribute("minPassphraseLength", properties.getMinPassphraseLength());
        model.addAttribute("maxMediaMb", properties.getMaxMediaBytes() / (1024 * 1024));
        return "backup/index";
    }

    @GetMapping("/fragments/snapshots")
    @PreAuthorize("@access.can('backup:snapshots:read')")
    public String snapshotsFragment(Model model) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        List<BackupSnapshot> snapshots = orchestrator.listSnapshots(instanceId);
        model.addAttribute("snapshots", snapshots);
        model.addAttribute("hasRunningSnapshots", snapshots.stream().anyMatch(BackupSnapshot::isRunning));
        return "backup/fragments/snapshots-table :: snapshotsTable";
    }

    @PostMapping("/create")
    @PreAuthorize("@access.can('backup:snapshots:create')")
    public String create(
            @RequestParam(defaultValue = "INSTANCE") String scope,
            @RequestParam(required = false) UUID siteId,
            @RequestParam(defaultValue = "true") boolean includeConfig,
            @RequestParam(defaultValue = "true") boolean includeData,
            @RequestParam(defaultValue = "false") boolean includeMedia,
            @RequestParam(required = false) List<String> moduleIds,
            @RequestParam(defaultValue = "PASSPHRASE") String keyMode,
            @RequestParam(required = false) String passphrase,
            @RequestParam(required = false) String passphraseConfirm,
            HttpServletRequest httpRequest,
            RedirectAttributes redirect
    ) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        UUID actorId = platformAPI.currentUser().id();

        char[] secretChars = null;
        try {
            BackupScope backupScope = "SITE".equalsIgnoreCase(scope) ? BackupScope.SITE : BackupScope.INSTANCE;
            if (backupScope == BackupScope.SITE) {
                if (siteId == null) {
                    redirect.addFlashAttribute("error", "Seleccione un sitio para el respaldo por sitio.");
                    return "redirect:/admin/backups";
                }
                if (siteContextProvider != null && siteContextProvider.findSitesForInstance(instanceId).stream()
                        .noneMatch(s -> s.id().equals(siteId))) {
                    redirect.addFlashAttribute("error", "El sitio seleccionado no pertenece a esta instancia.");
                    return "redirect:/admin/backups";
                }
            }

            Set<BackupCategory> categories = EnumSet.noneOf(BackupCategory.class);
            if (includeConfig) categories.add(BackupCategory.CONFIG);
            if (includeData) categories.add(BackupCategory.DATA);
            if (includeMedia) categories.add(BackupCategory.MEDIA);
            if (categories.isEmpty()) {
                categories.add(BackupCategory.CONFIG);
            }

            String normalizedKeyMode = BackupSnapshot.KEY_MODE_INSTANCE_KEY.equalsIgnoreCase(keyMode)
                    ? BackupSnapshot.KEY_MODE_INSTANCE_KEY
                    : BackupSnapshot.KEY_MODE_PASSPHRASE;

            if (BackupSnapshot.KEY_MODE_PASSPHRASE.equals(normalizedKeyMode)) {
                if (passphrase == null || passphrase.length() < properties.getMinPassphraseLength()) {
                    redirect.addFlashAttribute("error",
                            "La passphrase debe tener al menos " + properties.getMinPassphraseLength() + " caracteres.");
                    return "redirect:/admin/backups";
                }
                if (!passphrase.equals(passphraseConfirm)) {
                    redirect.addFlashAttribute("error", "La confirmación de passphrase no coincide.");
                    return "redirect:/admin/backups";
                }
                secretChars = passphrase.toCharArray();
            }

            Set<String> selectedModules = moduleIds != null ? new LinkedHashSet<>(moduleIds) : Set.of();
            BackupRequestDto dto = new BackupRequestDto(
                    instanceId,
                    backupScope == BackupScope.SITE ? siteId : null,
                    backupScope,
                    categories,
                    selectedModules,
                    includeMedia,
                    normalizedKeyMode,
                    BackupSnapshot.TIER_MANUAL,
                    actorId,
                    httpRequest.getRemoteAddr()
            );

            orchestrator.startBackupAsync(dto, secretChars);
            redirect.addFlashAttribute("success",
                    "Respaldo iniciado en segundo plano. Cuando termine podrás descargarlo de forma segura desde la tabla.");
        } catch (IllegalArgumentException | IllegalStateException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        } finally {
            if (secretChars != null) {
                Arrays.fill(secretChars, '\0');
            }
        }
        return "redirect:/admin/backups";
    }

    @GetMapping("/{id}/download")
    @PreAuthorize("@access.can('backup:snapshots:download')")
    public ResponseEntity<byte[]> download(@PathVariable UUID id, HttpServletRequest httpRequest) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        UUID actorId = platformAPI.currentUser().id();

        BackupOrchestratorService.DownloadedBackup downloaded =
                orchestrator.downloadSnapshot(id, instanceId, actorId, httpRequest.getRemoteAddr());

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_OCTET_STREAM);
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(downloaded.filename(), StandardCharsets.UTF_8)
                .build());
        headers.setCacheControl(CacheControl.noStore().mustRevalidate());
        headers.set("Pragma", "no-cache");
        headers.set("X-Content-Type-Options", "nosniff");
        headers.set("X-Backup-SHA256", downloaded.sha256());

        return ResponseEntity.ok()
                .headers(headers)
                .contentLength(downloaded.data().length)
                .body(downloaded.data());
    }

    @PostMapping("/{id}/delete")
    @PreAuthorize("@access.can('backup:snapshots:delete')")
    public String delete(@PathVariable UUID id, HttpServletRequest httpRequest, RedirectAttributes redirect) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        UUID actorId = platformAPI.currentUser().id();
        try {
            orchestrator.deleteSnapshot(id, instanceId, actorId, httpRequest.getRemoteAddr());
            redirect.addFlashAttribute("success", "Respaldo eliminado correctamente.");
        } catch (Exception e) {
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/backups";
    }

    @PostMapping("/policy")
    @PreAuthorize("@access.can('backup:config:manage')")
    public String updatePolicy(
            @RequestParam(defaultValue = "false") boolean enabled,
            @RequestParam(defaultValue = "true") boolean includeData,
            @RequestParam(defaultValue = "false") boolean includeMedia,
            @RequestParam(defaultValue = "7") int retainDaily,
            @RequestParam(defaultValue = "4") int retainWeekly,
            @RequestParam(defaultValue = "3") int retainMonthly,
            HttpServletRequest httpRequest,
            RedirectAttributes redirect
    ) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        UUID actorId = platformAPI.currentUser().id();
        try {
            orchestrator.savePolicy(instanceId, actorId, enabled, includeData, includeMedia,
                    retainDaily, retainWeekly, retainMonthly, httpRequest.getRemoteAddr());
            redirect.addFlashAttribute("success", "Política de respaldos programados guardada.");
        } catch (IllegalStateException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/backups";
    }

    @PostMapping("/restore/dry-run")
    @PreAuthorize("@access.can('backup:snapshots:restore')")
    public String restoreDryRun(
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) String passphrase,
            @RequestParam(defaultValue = "false") boolean includeData,
            HttpServletRequest httpRequest,
            RedirectAttributes redirect
    ) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        UUID actorId = platformAPI.currentUser().id();
        char[] secretChars = (passphrase != null && !passphrase.isEmpty()) ? passphrase.toCharArray() : null;
        try {
            if (file == null || file.isEmpty()) {
                redirect.addFlashAttribute("error", "Seleccione un archivo .btbak.enc para simular la restauración.");
                return "redirect:/admin/backups";
            }
            RestoreSummaryDto summary = restoreService.stageAndDryRun(
                    instanceId, null, file.getBytes(), secretChars, includeData, actorId, httpRequest.getRemoteAddr());
            redirect.addFlashAttribute("restoreSummary", summary);
            redirect.addFlashAttribute("success",
                    "Simulación (dry-run) completada: el paquete superó la verificación criptográfica y de integridad SHA-256.");
        } catch (Exception e) {
            redirect.addFlashAttribute("error", "Error en simulación de restauración: " + e.getMessage());
        } finally {
            if (secretChars != null) {
                Arrays.fill(secretChars, '\0');
            }
        }
        return "redirect:/admin/backups";
    }

    @PostMapping("/restore/apply")
    @PreAuthorize("@access.can('backup:snapshots:restore')")
    public String restoreApply(
            @RequestParam String stagingToken,
            @RequestParam(defaultValue = "true") boolean createSafetySnapshot,
            @RequestParam(required = false) String safetyPassphrase,
            HttpServletRequest httpRequest,
            RedirectAttributes redirect
    ) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        UUID actorId = platformAPI.currentUser().id();
        char[] safetyChars = (safetyPassphrase != null && !safetyPassphrase.isEmpty()) ? safetyPassphrase.toCharArray() : null;
        try {
            RestoreSummaryDto result = restoreService.executeStagedRestore(
                    stagingToken, instanceId, actorId, createSafetySnapshot, safetyChars, httpRequest.getRemoteAddr());
            redirect.addFlashAttribute("restoreSummary", result);
            if (result.hasErrors()) {
                redirect.addFlashAttribute("error", "La restauración reportó errores y se revirtió transaccionalmente.");
            } else {
                redirect.addFlashAttribute("success",
                        "Restauración aplicada correctamente (" + result.totalCreated() + " creados, "
                                + result.totalUpdated() + " actualizados, " + result.totalSkipped() + " omitidos).");
            }
        } catch (Exception e) {
            redirect.addFlashAttribute("error", "Error aplicando restauración: " + e.getMessage());
        } finally {
            if (safetyChars != null) {
                Arrays.fill(safetyChars, '\0');
            }
        }
        return "redirect:/admin/backups";
    }
}
