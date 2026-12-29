package io.blocktics.apps.cms.api;

import io.blocktics.apps.cms.dto.PageDto;
import io.blocktics.apps.cms.service.PageService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/cms/pages")
public class PageApiController {

    private final PageService pageService;

    public PageApiController(PageService pageService) {
        this.pageService = pageService;
    }

    @GetMapping
    @PreAuthorize("@access.can('cms:pages:read')")
    public List<PageDto> list(@RequestParam(required = false) UUID instanceId) {
        return instanceId == null ? pageService.findAll() : pageService.findByInstance(instanceId);
    }

    @GetMapping("/{id}")
    @PreAuthorize("@access.can('cms:pages:read')")
    public ResponseEntity<PageDto> getById(@PathVariable UUID id) {
        return pageService.findById(id)
            .map(ResponseEntity::ok)
            .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping
    @PreAuthorize("@access.can('cms:pages:write')")
    public ResponseEntity<PageDto> create(@Valid @RequestBody PageDto dto, Authentication auth) {
        // authorId viene del Security context — lo asigna el caller (PlatformAPI en impl futura)
        PageDto created = pageService.create(dto);
        return ResponseEntity.status(201).body(created);
    }

    @PutMapping("/{id}")
    @PreAuthorize("@access.can('cms:pages:write')")
    public ResponseEntity<PageDto> update(@PathVariable UUID id, @Valid @RequestBody PageDto dto) {
        return pageService.update(id, dto)
            .map(ResponseEntity::ok)
            .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/{id}/publish")
    @PreAuthorize("@access.can('cms:pages:write')")
    public ResponseEntity<PageDto> publish(@PathVariable UUID id) {
        return pageService.publish(id)
            .map(ResponseEntity::ok)
            .orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@access.can('cms:pages:delete')")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        return pageService.delete(id)
            ? ResponseEntity.noContent().build()
            : ResponseEntity.notFound().build();
    }
}
