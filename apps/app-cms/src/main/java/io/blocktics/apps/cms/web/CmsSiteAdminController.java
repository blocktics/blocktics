package io.blocktics.apps.cms.web;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.cms.domain.CmsTemplate;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.dto.SiteTemplateSpec;
import io.blocktics.apps.cms.dto.SiteThemeConfig;
import io.blocktics.apps.cms.initializer.CmsDeclarativeSiteInitializerHandler;
import io.blocktics.apps.cms.initializer.SiteBlueprintCatalog;
import io.blocktics.apps.cms.initializer.SiteBlueprintProvisioner;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.apps.cms.service.CmsTemplateService;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.initializer.InitializerContext;
import io.blocktics.platform.initializer.InitializerSites;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Controller
@RequestMapping("/admin/cms/sites")
@PreAuthorize("@access.can('cms:sites:read')")
public class CmsSiteAdminController {

    private static final Logger log = LoggerFactory.getLogger(CmsSiteAdminController.class);

    private final SiteRepository siteRepository;
    private final CmsTemplateService templateService;
    private final CmsDeclarativeSiteInitializerHandler declarativeSiteInitializer;
    private final SiteBlueprintCatalog blueprintCatalog;
    private final SiteBlueprintProvisioner blueprintProvisioner;
    private final PlatformAPI platformAPI;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Value("${blocktics.initializer.dir:}")
    private String configuredInitializerDir = "";

    public CmsSiteAdminController(SiteRepository siteRepository,
                                  CmsTemplateService templateService,
                                  CmsDeclarativeSiteInitializerHandler declarativeSiteInitializer,
                                  SiteBlueprintCatalog blueprintCatalog,
                                  SiteBlueprintProvisioner blueprintProvisioner,
                                  PlatformAPI platformAPI) {
        this.siteRepository = siteRepository;
        this.templateService = templateService;
        this.declarativeSiteInitializer = declarativeSiteInitializer;
        this.blueprintCatalog = blueprintCatalog;
        this.blueprintProvisioner = blueprintProvisioner;
        this.platformAPI = platformAPI;
    }

    @PreAuthorize("@access.can('cms:sites:manage')")
    @PostMapping("/provision-blueprint")
    public String provisionBlueprint(@RequestParam String blueprintId,
                                     @RequestParam(required = false) String siteName,
                                     @RequestParam(required = false) String siteCode,
                                     @RequestParam(required = false) String domain,
                                     @RequestParam(required = false) String themePreset,
                                     @RequestParam(required = false) String primaryColor,
                                     @RequestParam(required = false) String accentColor,
                                     @RequestParam(required = false) String surfaceColor,
                                     @RequestParam(required = false) String headerStyle,
                                     HttpSession session,
                                     RedirectAttributes redirectAttrs) {
        try {
            var tenant = platformAPI.currentTenant();
            var user = platformAPI.currentUser();
            SiteThemeConfig theme = SiteThemeConfig.withOverrides(
                    themePreset, primaryColor, accentColor, surfaceColor, headerStyle
            );
            Site created = blueprintProvisioner.provision(
                    tenant.instanceId(),
                    tenant.organizationId(),
                    user != null ? user.id() : null,
                    blueprintId,
                    siteName,
                    siteCode,
                    domain,
                    theme
            );
            if (session != null) {
                session.setAttribute("cms_active_site_id", created.getId());
            }
            redirectAttrs.addFlashAttribute("successMessage",
                    "Sitio '" + created.getName() + "' creado con el blueprint '" + blueprintId
                            + "' y paleta personalizada. Disponible en /public/" + created.getCode());
        } catch (Exception e) {
            log.error("Error aprovisionando blueprint '{}': {}", blueprintId, e.getMessage(), e);
            redirectAttrs.addFlashAttribute("errorMessage", "Error creando sitio desde blueprint: " + e.getMessage());
        }
        return "redirect:/admin/cms/sites";
    }

    @PreAuthorize("@access.can('cms:sites:manage')")
    @PostMapping("/{id}/set-default")
    public String setDefaultSite(@PathVariable UUID id,
                                 @RequestParam(required = false) String homePageSlug,
                                 RedirectAttributes redirectAttrs) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        List<Site> sites = siteRepository.findByInstanceId(instanceId);
        Site target = sites.stream().filter(s -> id.equals(s.getId())).findFirst().orElse(null);
        if (target == null) {
            redirectAttrs.addFlashAttribute("errorMessage", "Sitio no encontrado.");
            return "redirect:/admin/cms/sites";
        }
        for (Site s : sites) {
            Map<String, Object> cfg = s.getConfig() != null
                    ? new LinkedHashMap<>(s.getConfig())
                    : new LinkedHashMap<>();
            if (id.equals(s.getId())) {
                cfg.put("isDefault", true);
                if (homePageSlug != null && !homePageSlug.isBlank()) {
                    cfg.put("homePageSlug", homePageSlug.trim());
                }
                s.setConfig(cfg);
                siteRepository.save(s);
            } else if (Boolean.TRUE.equals(cfg.get("isDefault"))) {
                cfg.put("isDefault", false);
                s.setConfig(cfg);
                siteRepository.save(s);
            }
        }
        redirectAttrs.addFlashAttribute("successMessage",
                "Sitio '" + target.getName() + "' establecido como página principal en '/'.");
        return "redirect:/admin/cms/sites";
    }

    /** Un sitio del initializer del workspace; {@code key} es su carpeta en modo multi-sitio ({@code null} si es de un solo sitio). */
    public record WorkspaceInitializerInfo(String key, String code, String name, Path dir) {}

    /**
     * Sitios del initializer del workspace: uno si {@code site.json} está en la raíz, o uno por subcarpeta
     * en modo multi-sitio (en el orden de {@code sites} del {@code manifest.json} raíz).
     */
    private List<WorkspaceInitializerInfo> resolveWorkspaceInitializers() {
        if (configuredInitializerDir == null || configuredInitializerDir.isBlank()) {
            return List.of();
        }
        Path root = Path.of(configuredInitializerDir.trim()).toAbsolutePath().normalize();
        if (InitializerSites.isSingleSite(root)) {
            return readWorkspaceSite(null, root).map(List::of).orElse(List.of());
        }
        try {
            return InitializerSites.discover(root, readManifestSites(root)).stream()
                    .map(site -> readWorkspaceSite(site.key(), site.dir()))
                    .flatMap(Optional::stream)
                    .toList();
        } catch (Exception e) {
            log.warn("No se pudieron listar los sitios del initializer en {}: {}", root, e.getMessage());
            return List.of();
        }
    }

    private List<String> readManifestSites(Path root) {
        Path manifest = root.resolve("manifest.json");
        if (!Files.isRegularFile(manifest)) {
            return List.of();
        }
        try (InputStream in = Files.newInputStream(manifest)) {
            JsonNode sites = objectMapper.readTree(in).path("sites");
            List<String> keys = new java.util.ArrayList<>();
            sites.forEach(n -> keys.add(n.asString("")));
            return keys;
        } catch (Exception e) {
            log.warn("No se pudo leer {}: {}", manifest, e.getMessage());
            return List.of();
        }
    }

    private Optional<WorkspaceInitializerInfo> readWorkspaceSite(String key, Path dir) {
        Path siteFile = dir.resolve("site.json");
        if (!Files.isRegularFile(siteFile)) {
            return Optional.empty();
        }
        try (InputStream in = Files.newInputStream(siteFile)) {
            JsonNode root = objectMapper.readTree(in);
            String code = root.path("code").asString("main").trim().toLowerCase();
            String name = root.path("name").asString(code).trim();
            if (code.isBlank()) code = "main";
            if (name.isBlank()) name = code;
            return Optional.of(new WorkspaceInitializerInfo(key, code, name, dir));
        } catch (Exception e) {
            log.warn("No se pudo leer site.json en {}: {}", siteFile, e.getMessage());
            return Optional.empty();
        }
    }

    private String resolveBuiltinSiteCode(String blueprintId) {
        if (blueprintId == null || blueprintId.isBlank()) {
            return "demo";
        }
        String sanitized = blueprintId.trim().toLowerCase().replaceAll("[^a-z0-9\\-_]", "");
        ClassPathResource res = new ClassPathResource("initializers/" + sanitized + "/site.json");
        if (res.exists()) {
            try (InputStream in = res.getInputStream()) {
                JsonNode root = objectMapper.readTree(in);
                String code = root.path("code").asString("").trim().toLowerCase();
                if (!code.isBlank()) {
                    return code;
                }
            } catch (Exception ignored) {}
        }
        return sanitized;
    }

    @PreAuthorize("@access.can('cms:sites:manage')")
    @PostMapping("/apply-initializer")
    public String applyInitializer(@RequestParam(defaultValue = "demo-site") String blueprintId,
                                   @RequestParam(defaultValue = "builtin") String source,
                                   @RequestParam(required = false) String siteKey,
                                   RedirectAttributes redirectAttrs) {
        try {
            var tenant = platformAPI.currentTenant();
            var user = platformAPI.currentUser();
            java.util.Map<String, Object> attrs = new java.util.HashMap<>();
            if (user != null && user.id() != null) {
                attrs.put("ownerUserId", user.id());
            }
            if (tenant.organizationId() != null) {
                attrs.put("organizationId", tenant.organizationId());
            }
            attrs.put("refreshExisting", true);

            Path initializerDir = null;
            String resolvedBlueprintId = blueprintId;
            String resolvedSiteCode;
            String displayName;

            if ("workspace".equalsIgnoreCase(source)) {
                Optional<WorkspaceInitializerInfo> wsOpt = resolveWorkspaceInitializers().stream()
                        .filter(ws -> siteKey == null || siteKey.isBlank() ? ws.key() == null : siteKey.equals(ws.key()))
                        .findFirst();
                if (wsOpt.isEmpty()) {
                    redirectAttrs.addFlashAttribute("errorMessage", "Este workspace no tiene un Site Initializer propio configurado.");
                    return "redirect:/admin/cms/sites";
                }
                WorkspaceInitializerInfo ws = wsOpt.get();
                initializerDir = ws.dir();
                resolvedBlueprintId = ws.code();
                resolvedSiteCode = ws.code();
                displayName = ws.name();
            } else {
                resolvedSiteCode = resolveBuiltinSiteCode(blueprintId);
                displayName = blueprintId;
            }

            InitializerContext ctx = new InitializerContext(
                    tenant.instanceId(),
                    tenant.instanceDomain() != null ? tenant.instanceDomain() : resolvedSiteCode + ".local",
                    displayName,
                    "es-CO",
                    "America/Bogota",
                    resolvedBlueprintId,
                    false,
                    initializerDir,
                    attrs
            );
            if (initializerDir != null && siteKey != null && !siteKey.isBlank()) {
                ctx = ctx.forSite(siteKey, initializerDir);
            }

            if (!declarativeSiteInitializer.supports(ctx)) {
                redirectAttrs.addFlashAttribute("errorMessage", "Site Initializer no encontrado: " + displayName);
                return "redirect:/admin/cms/sites";
            }

            declarativeSiteInitializer.initialize(ctx);
            redirectAttrs.addFlashAttribute("successMessage",
                    "Site Initializer '" + displayName + "' aplicado correctamente. Ya puedes abrir el sitio en /public/" + resolvedSiteCode);
        } catch (Exception e) {
            log.error("Error aplicando Site Initializer '{}' (source='{}'): {}", blueprintId, source, e.getMessage(), e);
            redirectAttrs.addFlashAttribute("errorMessage", "Error aplicando Site Initializer: " + e.getMessage());
        }
        return "redirect:/admin/cms/sites";
    }

    private record TenantContext(UUID instanceId, UUID organizationId) {}

    private TenantContext resolveTenant() {
        var tenant = platformAPI.currentTenant();
        return new TenantContext(tenant.instanceId(), tenant.organizationId());
    }

    public record SiteTemplateCard(CmsTemplate template, SiteTemplateSpec spec) {}

    @GetMapping
    public String list(@RequestParam(required = false, defaultValue = "sites") String tab,
                       @RequestParam(required = false, defaultValue = "ALL") String vertical,
                       Model model) {
        TenantContext tenant = resolveTenant();
        List<Site> sites;
        if (tenant.instanceId() != null) {
            sites = siteRepository.findByInstanceId(tenant.instanceId());
        } else {
            throw new IllegalStateException("No se pudo resolver el tenant autenticado");
        }

        List<CmsTemplate> siteTemplates = templateService.findAllByType(CmsTemplate.TemplateType.SITE);
        if (siteTemplates.isEmpty()) {
            templateService.seedDefaultTemplates();
            siteTemplates = templateService.findAllByType(CmsTemplate.TemplateType.SITE);
        }

        List<SiteTemplateCard> siteTemplateCards = siteTemplates.stream()
            .map(t -> new SiteTemplateCard(t, templateService.parseSiteSpec(t.getContent())))
            .toList();

        String activeTab = switch (tab != null ? tab.toLowerCase() : "sites") {
            case "templates" -> "templates";
            case "blueprints" -> "blueprints";
            default -> "sites";
        };
        model.addAttribute("activeTab", activeTab);
        model.addAttribute("sites", sites);
        model.addAttribute("siteTemplateCards", siteTemplateCards);
        model.addAttribute("siteTemplatesCount", siteTemplateCards.size());
        model.addAttribute("blueprints", blueprintCatalog.findByVertical(vertical));
        model.addAttribute("blueprintsCount", blueprintCatalog.findAll().size());
        model.addAttribute("selectedVertical", vertical != null ? vertical.toUpperCase() : "ALL");
        model.addAttribute("themePresets", SiteThemeConfig.allPresets());
        model.addAttribute("workspaceInitializers", resolveWorkspaceInitializers());
        model.addAttribute("pageTitle", "Sitios");
        return "cms/sites/list";
    }

    @PreAuthorize("@access.can('cms:sites:manage')")
    @GetMapping("/new")
    public String newForm(Model model) {
        TenantContext tenant = resolveTenant();
        model.addAttribute("site", new Site());
        model.addAttribute("formAction", "/admin/cms/sites");
        model.addAttribute("statuses", Site.SiteStatus.values());
        if (tenant.instanceId() != null) {
            try {
                model.addAttribute("currentInstanceId", tenant.instanceId());
                var instance = platformAPI.currentTenant();
                model.addAttribute("currentInstanceDomain", instance.instanceDomain());
            } catch (Exception ignored) {}
        }

        List<CmsTemplate> siteTemplates = templateService.findActiveByType(CmsTemplate.TemplateType.SITE);
        if (siteTemplates.isEmpty()) {
            templateService.seedDefaultTemplates();
            siteTemplates = templateService.findActiveByType(CmsTemplate.TemplateType.SITE);
        }
        model.addAttribute("siteTemplates", siteTemplates);
        model.addAttribute("siteTheme", SiteThemeConfig.presetOf("modern-indigo"));
        model.addAttribute("themePresets", SiteThemeConfig.allPresets());
        return "cms/sites/form";
    }

    @PreAuthorize("@access.can('cms:sites:manage')")
    @PostMapping
    public String create(@ModelAttribute Site site,
                         @RequestParam(required = false) UUID siteTemplateId,
                         @RequestParam(required = false) String themePreset,
                         @RequestParam(required = false) String primaryColor,
                         @RequestParam(required = false) String accentColor,
                         @RequestParam(required = false) String surfaceColor,
                         @RequestParam(required = false) String headerStyle,
                         HttpSession session,
                         RedirectAttributes ra) {
        try {
            TenantContext tenant = resolveTenant();
            if (tenant.instanceId() == null) throw new IllegalStateException("El tenant es requerido");
            site.setInstanceId(tenant.instanceId());
            site.setOrganizationId(tenant.organizationId() != null ? tenant.organizationId() : tenant.instanceId());
            applyThemeToSite(site, themePreset, primaryColor, accentColor, surfaceColor, headerStyle);
            Site saved = siteRepository.save(site);
            if (session != null) {
                session.setAttribute("cms_active_site_id", saved.getId());
            }
            if (siteTemplateId != null) {
                int pagesCreated = templateService.applySiteTemplate(saved, siteTemplateId);
                ra.addFlashAttribute("successMessage",
                    "Sitio creado correctamente con " + pagesCreated + " páginas generadas desde la plantilla.");
            } else {
                ra.addFlashAttribute("successMessage", "Sitio creado correctamente");
            }
        } catch (Exception e) {
            log.error("Error creando sitio", e);
            ra.addFlashAttribute("errorMessage", "Error al crear sitio: " + e.getMessage());
        }
        return "redirect:/admin/cms/sites";
    }

    @PreAuthorize("@access.can('cms:sites:manage')")
    @GetMapping("/{id}/customizer")
    public String customizer(@PathVariable UUID id) {
        // Ruta histórica: la apariencia vive ahora en /admin/cms/appearance (ADR-0056).
        return "redirect:/admin/cms/appearance?siteId=" + id;
    }

    @PreAuthorize("@access.can('cms:sites:manage')")
    @PostMapping(value = "/{id}/customizer", produces = "application/json")
    @ResponseBody
    public ResponseEntity<?> saveCustomizer(@PathVariable UUID id,
                                            @RequestBody Map<String, Object> themePayload) {
        UUID instanceId = resolveTenant().instanceId();
        return siteRepository.findByIdAndInstanceId(id, instanceId).map(site -> {
            SiteThemeConfig theme = SiteThemeConfig.fromMap(themePayload);
            Map<String, Object> cfg = site.getConfig() != null
                    ? new LinkedHashMap<>(site.getConfig())
                    : new LinkedHashMap<>();
            cfg.put("theme", theme.toMap());
            site.setConfig(cfg);
            siteRepository.save(site);
            return ResponseEntity.ok(Map.of("success", true, "theme", theme.toMap()));
        }).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PreAuthorize("@access.can('cms:sites:manage')")
    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable UUID id, Model model) {
        UUID instanceId = resolveTenant().instanceId();
        return siteRepository.findByIdAndInstanceId(id, instanceId).map(site -> {
            model.addAttribute("site", site);
            model.addAttribute("formAction", "/admin/cms/sites/" + id);
            model.addAttribute("statuses", Site.SiteStatus.values());
            model.addAttribute("siteTheme", SiteThemeConfig.fromSite(site));
            model.addAttribute("themePresets", SiteThemeConfig.allPresets());
            return "cms/sites/form";
        }).orElse("redirect:/admin/cms/sites");
    }

    @PreAuthorize("@access.can('cms:sites:manage')")
    @PostMapping("/{id}")
    public String update(@PathVariable UUID id,
                         @ModelAttribute Site updated,
                         RedirectAttributes ra) {
        UUID instanceId = resolveTenant().instanceId();
        return siteRepository.findByIdAndInstanceId(id, instanceId).map(site -> {
            site.setName(updated.getName());
            site.setCode(updated.getCode());
            site.setDomain(updated.getDomain());
            site.setDescription(updated.getDescription());
            site.setLocale(updated.getLocale());
            site.setStatus(updated.getStatus());
            // La apariencia (config.theme) solo se edita en el Personalizador (ADR-0056).
            siteRepository.save(site);
            ra.addFlashAttribute("successMessage", "Sitio actualizado");
            return "redirect:/admin/cms/sites";
        }).orElseGet(() -> {
            ra.addFlashAttribute("errorMessage", "Sitio no encontrado");
            return "redirect:/admin/cms/sites";
        });
    }

    private void applyThemeToSite(Site site,
                                  String themePreset,
                                  String primaryColor,
                                  String accentColor,
                                  String surfaceColor,
                                  String headerStyle) {
        if (themePreset == null && primaryColor == null && accentColor == null && surfaceColor == null && headerStyle == null) {
            return;
        }
        Map<?, ?> existingTheme = (site.getConfig() != null && site.getConfig().get("theme") instanceof Map<?, ?> m)
                ? m
                : null;
        SiteThemeConfig theme = SiteThemeConfig.mergeOverrides(
                existingTheme, themePreset, primaryColor, accentColor, surfaceColor, headerStyle
        );
        Map<String, Object> cfg = site.getConfig() != null
                ? new LinkedHashMap<>(site.getConfig())
                : new LinkedHashMap<>();
        cfg.put("theme", theme.toMap());
        site.setConfig(cfg);
    }

    @PreAuthorize("@access.can('cms:sites:manage')")
    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes ra) {
        UUID instanceId = resolveTenant().instanceId();
        if (siteRepository.existsByIdAndInstanceId(id, instanceId)) siteRepository.deleteById(id);
        ra.addFlashAttribute("successMessage", "Sitio eliminado");
        return "redirect:/admin/cms/sites";
    }
}
