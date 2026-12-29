package io.blocktics.initializer.service;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import io.blocktics.initializer.config.InitializerManifest;
import io.blocktics.initializer.config.InitializerProperties;
import io.blocktics.initializer.domain.SetupForm;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Ejecuta la inicialización automática de una instancia al arrancar el contenedor cuando
 * {@code blocktics.initializer.headless=true} y el sistema aún no ha sido configurado.
 *
 * Orden {@code @Order(20)}: corre después de {@code DataInitializationService} ({@code @Order(10)})
 * para garantizar que los roles y permisos base ya existen en la BD.
 */
@Component
@Order(20)
@ConditionalOnProperty(prefix = "blocktics.features.site-initializer", name = "enabled", havingValue = "true", matchIfMissing = true)
public class HeadlessInitializerRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(HeadlessInitializerRunner.class);
    private static final String MANIFEST_FILE = "manifest.json";

    private final InitializerProperties properties;
    private final SetupService setupService;
    private final ObjectMapper objectMapper;

    public HeadlessInitializerRunner(InitializerProperties properties,
                                     SetupService setupService,
                                     ObjectMapper objectMapper) {
        this.properties = properties;
        this.setupService = setupService;
        this.objectMapper = objectMapper;
    }

    @Override
    public void run(String... args) {
        if (!properties.isHeadless()) {
            log.debug("Headless initializer deshabilitado (blocktics.initializer.headless=false)");
            return;
        }

        Path initializerDir = resolveDir(properties.getDir());
        InitializerManifest manifest = loadManifest(initializerDir);
        SetupForm form = buildForm(manifest);
        Map<String, Object> attributes = manifest.attributes() != null ? manifest.attributes() : Map.of();
        List<String> sites = manifest.sites() != null ? manifest.sites() : List.of();

        if (setupService.isAlreadySetup()) {
            setupService.provisionFirstAdmin(form);
            if (initializerDir != null && Files.isDirectory(initializerDir)) {
                log.info("Sistema ya inicializado — verificando Site Initializers pendientes en {}", initializerDir);
                setupService.runPendingInitializers(form, initializerDir, attributes, sites);
            } else {
                log.info("Sistema ya inicializado — omitiendo provisión headless");
            }
            return;
        }

        validateRequiredFields(form);

        log.info("Ejecutando provisión headless: sitio='{}', dominio='{}', blueprint='{}', apps={}",
                form.getSiteName(), form.getDomain(), form.getBlueprintId(), form.resolveAppsToInstall());

        setupService.executeSetup(form, initializerDir, attributes, sites);
    }

    private Path resolveDir(String dir) {
        if (dir == null || dir.isBlank()) {
            return null;
        }
        return Path.of(dir.trim()).toAbsolutePath().normalize();
    }

    private InitializerManifest loadManifest(Path initializerDir) {
        if (initializerDir == null) {
            return InitializerManifest.empty();
        }
        Path manifestPath = initializerDir.resolve(MANIFEST_FILE);
        if (!Files.isRegularFile(manifestPath)) {
            log.info("No se encontró {} en {} — usando solo propiedades/env vars", MANIFEST_FILE, initializerDir);
            return InitializerManifest.empty();
        }
        try {
            log.info("Cargando manifest de initializer desde {}", manifestPath);
            return objectMapper.readValue(manifestPath.toFile(), InitializerManifest.class);
        } catch (JacksonException e) {
            throw new IllegalStateException("No se pudo leer " + manifestPath + ": " + e.getMessage(), e);
        }
    }

    private SetupForm buildForm(InitializerManifest manifest) {
        SetupForm form = new SetupForm();
        form.setBlueprintId(firstNonBlank(properties.getBlueprintId(), manifest.blueprintId()));
        form.setSiteName(firstNonBlank(properties.getSiteName(), manifest.siteName()));
        form.setOrganizationName(firstNonBlank(properties.getOrganizationName(), manifest.organizationName(), form.getSiteName()));
        form.setDomain(firstNonBlank(properties.getDomain(), manifest.domain()));
        form.setDescription(firstNonBlank(properties.getDescription(), manifest.description()));
        form.setLocale(firstNonBlank(properties.getLocale(), manifest.locale(), "es-CO"));
        form.setTimezone(firstNonBlank(properties.getTimezone(), manifest.timezone(), "America/Bogota"));

        boolean demo = properties.getLoadDemoData() != null
                ? properties.getLoadDemoData()
                : Boolean.TRUE.equals(manifest.loadDemoData());
        form.setLoadDemoData(demo);

        List<String> apps = !properties.getApps().isEmpty()
                ? properties.getApps()
                : (manifest.apps() != null ? manifest.apps() : List.of());

        // En modo headless las apps provienen explícitamente del manifest/env (no del toggle default del wizard)
        form.setInstallCms(false);
        form.setInstallCatalog(false);
        form.setSelectedApps(apps);

        form.setAdminUsername(properties.getAdminUsername());
        form.setAdminEmail(properties.getAdminEmail());
        form.setAdminPassword(properties.getAdminPassword());
        form.setAdminPasswordConfirm(properties.getAdminPassword());
        return form;
    }

    private void validateRequiredFields(SetupForm form) {
        requireNotBlank(form.getSiteName(), "blocktics.initializer.site-name (o manifest.json siteName)");
        requireNotBlank(form.getDomain(), "blocktics.initializer.domain (o manifest.json domain)");
        requireNotBlank(form.getAdminUsername(), "blocktics.initializer.admin-username");
        requireNotBlank(form.getAdminEmail(), "blocktics.initializer.admin-email");
        requireNotBlank(form.getAdminPassword(), "blocktics.initializer.admin-password");
    }

    private void requireNotBlank(String value, String propertyName) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Propiedad obligatoria faltante para inicialización headless: " + propertyName);
        }
    }

    private String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate.trim();
            }
        }
        return null;
    }
}
