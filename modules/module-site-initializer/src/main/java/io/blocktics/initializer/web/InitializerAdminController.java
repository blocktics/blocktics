package io.blocktics.initializer.web;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import io.blocktics.initializer.config.InitializerManifest;
import io.blocktics.initializer.config.InitializerProperties;
import io.blocktics.initializer.domain.SetupForm;
import io.blocktics.initializer.service.SetupService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Endpoint administrativo de plataforma para re-sincronizar de forma idempotente
 * el directorio {@code initializer/} del workspace sin necesidad de scripts externos.
 */
@RestController
@RequestMapping("/admin/setup")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class InitializerAdminController {

    private static final Logger log = LoggerFactory.getLogger(InitializerAdminController.class);

    private final SetupService setupService;
    private final InitializerProperties properties;
    private final ObjectMapper objectMapper;

    public InitializerAdminController(SetupService setupService,
                                      InitializerProperties properties,
                                      ObjectMapper objectMapper) {
        this.setupService = setupService;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/resync")
    public ResponseEntity<ResyncResult> resync(@RequestParam(defaultValue = "false") boolean force) {
        String dirProp = properties.getDir();
        if (dirProp == null || dirProp.isBlank()) {
            return ResponseEntity.badRequest()
                .body(new ResyncResult(false, force, List.of(), "blocktics.initializer.dir no está configurado"));
        }

        Path initializerDir = Path.of(dirProp.trim()).toAbsolutePath().normalize();
        if (!Files.isDirectory(initializerDir)) {
            return ResponseEntity.badRequest()
                .body(new ResyncResult(false, force, List.of(), "Directorio de initializer no existe"));
        }

        InitializerManifest manifest = loadManifest(initializerDir);
        SetupForm form = new SetupForm();
        form.setBlueprintId(properties.getBlueprintId() != null ? properties.getBlueprintId() : manifest.blueprintId());
        form.setLocale(properties.getLocale() != null ? properties.getLocale() : manifest.locale());
        form.setTimezone(properties.getTimezone() != null ? properties.getTimezone() : manifest.timezone());

        Map<String, Object> attributes = manifest.attributes() != null ? manifest.attributes() : Map.of();
        List<String> sites = manifest.sites() != null ? manifest.sites() : List.of();

        List<String> executed = setupService.resyncInitializers(form, initializerDir, attributes, sites, force);
        log.info("Re-sync de initializer completado (force={}): {} handlers ejecutados", force, executed.size());
        return ResponseEntity.ok(new ResyncResult(true, force, executed, "Re-sync completado"));
    }

    private InitializerManifest loadManifest(Path initializerDir) {
        Path manifestPath = initializerDir.resolve("manifest.json");
        if (!Files.isRegularFile(manifestPath)) {
            return InitializerManifest.empty();
        }
        try {
            return objectMapper.readValue(manifestPath.toFile(), InitializerManifest.class);
        } catch (JacksonException e) {
            throw new IllegalStateException("No se pudo leer manifest.json: " + e.getMessage(), e);
        }
    }

    public record ResyncResult(
        boolean success,
        boolean force,
        List<String> executedHandlers,
        String message
    ) {}
}
