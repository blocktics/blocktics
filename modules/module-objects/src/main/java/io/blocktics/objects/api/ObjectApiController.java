package io.blocktics.objects.api;

import io.blocktics.objects.domain.ObjectDefinition;
import io.blocktics.objects.security.ObjectAccess;
import io.blocktics.objects.service.ObjectDefinitionService;
import io.blocktics.objects.service.ObjectEntryService;
import io.blocktics.platform.security.PermissionNames;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * API REST de los registros de un objeto. Cada acción pide su permiso {@code objects:{código}:{acción}}
 * (ADR-0057). En un objeto «por sitio», quien solo tiene el permiso en algunos sitios debe indicar
 * {@code siteId}; quien lo tiene en un rol global ve y escribe en todos.
 */
@RestController
@RequestMapping("/api/v1/objects/{code}")
@PreAuthorize("isAuthenticated()")
public class ObjectApiController {

    private final ObjectEntryService entryService;
    private final ObjectDefinitionService definitionService;
    private final ObjectAccess objectAccess;

    public ObjectApiController(ObjectEntryService entryService,
                               ObjectDefinitionService definitionService,
                               ObjectAccess objectAccess) {
        this.entryService = entryService;
        this.definitionService = definitionService;
        this.objectAccess = objectAccess;
    }

    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> list(
            @PathVariable String code,
            @RequestParam(required = false) UUID siteId,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        Optional<ObjectDefinition> def = published(code);
        if (def.isEmpty()) return ResponseEntity.notFound().build();
        UUID site = def.get().isSiteScoped() ? siteId : null;
        if (!objectAccess.can(def.get(), ObjectAccess.READ, site)) {
            // Sin sitio y sin permiso global: si lo tiene en sitios concretos, que elija uno.
            Set<UUID> allowed = def.get().isSiteScoped() && site == null
                ? objectAccess.access().sitesWhere(PermissionNames.object(code, ObjectAccess.READ)) : Set.of();
            throw new AccessDeniedException(allowed.isEmpty()
                ? "No tienes permiso para ver estos registros."
                : "Indica siteId: solo puedes ver los registros de algunos sitios.");
        }
        ObjectEntryService.EntryPage result = site != null
            ? entryService.searchEntries(code, site, q, page, size)
            : entryService.searchEntries(code, q, page, size);
        return ResponseEntity.ok()
            .header("X-Total-Count", String.valueOf(result.total()))
            .header("X-Page", String.valueOf(result.page()))
            .header("X-Total-Pages", String.valueOf(result.totalPages()))
            .body(result.items());
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> get(@PathVariable String code, @PathVariable UUID id) {
        Optional<ObjectDefinition> def = published(code);
        if (def.isEmpty()) return ResponseEntity.notFound().build();
        Optional<Map<String, Object>> entry = entryService.getEntry(code, id);
        if (entry.isEmpty()) return ResponseEntity.notFound().build();
        objectAccess.require(def.get(), ObjectAccess.READ, ObjectAccess.siteOf(entry.get()));
        return ResponseEntity.ok(entry.get());
    }

    @PostMapping
    public ResponseEntity<?> create(@PathVariable String code,
                                    @RequestParam(required = false) UUID siteId,
                                    @RequestBody Map<String, Object> body) {
        Optional<ObjectDefinition> def = published(code);
        if (def.isEmpty()) return ResponseEntity.notFound().build();
        UUID site = def.get().isSiteScoped() ? siteId : null;
        objectAccess.require(def.get(), ObjectAccess.CREATE, site);
        try {
            Map<String, Object> created = site != null
                ? entryService.createEntry(null, site, code, body)
                : entryService.createEntry(code, body);
            return ResponseEntity.status(HttpStatus.CREATED).body(created);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> update(@PathVariable String code,
                                    @PathVariable UUID id,
                                    @RequestBody Map<String, Object> body) {
        Optional<ObjectDefinition> def = published(code);
        if (def.isEmpty()) return ResponseEntity.notFound().build();
        Optional<Map<String, Object>> entry = entryService.getEntry(code, id);
        if (entry.isEmpty()) return ResponseEntity.notFound().build();
        objectAccess.require(def.get(), ObjectAccess.UPDATE, ObjectAccess.siteOf(entry.get()));
        try {
            return entryService.updateEntry(code, id, body)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable String code, @PathVariable UUID id) {
        Optional<ObjectDefinition> def = published(code);
        if (def.isEmpty()) return ResponseEntity.notFound().build();
        Optional<Map<String, Object>> entry = entryService.getEntry(code, id);
        if (entry.isEmpty()) return ResponseEntity.notFound().build();
        objectAccess.require(def.get(), ObjectAccess.DELETE, ObjectAccess.siteOf(entry.get()));
        return entryService.deleteEntry(code, id)
            ? ResponseEntity.noContent().build()
            : ResponseEntity.notFound().build();
    }

    private Optional<ObjectDefinition> published(String code) {
        return definitionService.findByCode(code).filter(ObjectDefinition::isPublished);
    }
}
