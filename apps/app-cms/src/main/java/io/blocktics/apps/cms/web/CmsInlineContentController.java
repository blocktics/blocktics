package io.blocktics.apps.cms.web;

import io.blocktics.apps.cms.dto.InlineContent;
import io.blocktics.apps.cms.service.InlineContentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Contenidos desde el modo edición de la página. Los permisos los verifica {@link InlineContentService}, porque dependen
 * del sitio de la página y de si el contenido es global.
 */
@RestController
@RequestMapping("/admin/cms/sites/{siteId}/inline-contents")
@PreAuthorize("isAuthenticated()")
public class CmsInlineContentController {

    private static final Logger log = LoggerFactory.getLogger(CmsInlineContentController.class);

    private final InlineContentService service;

    public CmsInlineContentController(InlineContentService service) {
        this.service = service;
    }

    @GetMapping
    public List<InlineContent.Item> list(@PathVariable UUID siteId) {
        return service.list(siteId);
    }

    @GetMapping("/structures")
    public List<InlineContent.Structure> structures(@PathVariable UUID siteId) {
        return service.structures(siteId);
    }

    @GetMapping("/{id}")
    public InlineContent.Detail detail(@PathVariable UUID siteId, @PathVariable UUID id,
                                       @RequestParam(required = false) String locale) {
        return service.detail(siteId, id, locale);
    }

    @GetMapping("/{id}/card")
    public InlineContent.Card card(@PathVariable UUID siteId, @PathVariable UUID id,
                                   @RequestParam(required = false) String locale) {
        return service.card(siteId, id, locale);
    }

    @PostMapping
    public ResponseEntity<InlineContent.Card> create(@PathVariable UUID siteId,
                                                     @RequestParam(required = false) String viewLocale,
                                                     @RequestBody InlineContent.SaveRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(siteId, request, viewLocale));
    }

    @PostMapping("/{id}")
    public InlineContent.Card save(@PathVariable UUID siteId, @PathVariable UUID id,
                                   @RequestParam(required = false) String viewLocale,
                                   @RequestBody InlineContent.SaveRequest request) {
        return service.save(siteId, id, request, viewLocale);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> invalid(IllegalArgumentException e) {
        return message(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Map<String, String>> rejected(DataIntegrityViolationException e) {
        log.warn("La base de datos rechazó un contenido editado en la página: {}", e.getClass().getSimpleName());
        return message(HttpStatus.BAD_REQUEST, "No se pudo guardar: algún valor es demasiado largo o ya existe otro contenido con ese título.");
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Map<String, String>> denied(AccessDeniedException e) {
        return message(HttpStatus.FORBIDDEN, e.getMessage());
    }

    @ExceptionHandler(NoSuchElementException.class)
    ResponseEntity<Map<String, String>> missing(NoSuchElementException e) {
        return message(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ResponseEntity<Map<String, String>> conflict(OptimisticLockingFailureException e) {
        return message(HttpStatus.CONFLICT, "Otra persona cambió este contenido mientras lo editabas. Vuelve a abrirlo para ver su versión.");
    }

    private static ResponseEntity<Map<String, String>> message(HttpStatus status, String text) {
        return ResponseEntity.status(status).body(Map.of("message", text != null ? text : status.getReasonPhrase()));
    }
}
