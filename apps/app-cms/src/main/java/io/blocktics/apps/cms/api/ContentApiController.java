package io.blocktics.apps.cms.api;

import io.blocktics.apps.cms.dto.ContentDto;
import io.blocktics.apps.cms.service.ContentService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/cms/content")
public class ContentApiController {

    private final ContentService contentService;

    public ContentApiController(ContentService contentService) {
        this.contentService = contentService;
    }

    @GetMapping
    @PreAuthorize("@access.can('cms:content:read')")
    public List<ContentDto> list(@RequestParam(required = false) UUID instanceId,
                                  @RequestParam(required = false) UUID pageId) {
        if (pageId != null) return contentService.findByPage(pageId);
        return instanceId == null ? contentService.findAll() : contentService.findByInstance(instanceId);
    }

    @GetMapping("/{id}")
    @PreAuthorize("@access.can('cms:content:read')")
    public ResponseEntity<ContentDto> getById(@PathVariable UUID id) {
        return contentService.findById(id)
            .map(ResponseEntity::ok)
            .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping
    @PreAuthorize("@access.can('cms:content:write')")
    public ResponseEntity<ContentDto> create(@Valid @RequestBody ContentDto dto) {
        return ResponseEntity.status(201).body(contentService.create(dto));
    }

    @PutMapping("/{id}")
    @PreAuthorize("@access.can('cms:content:write')")
    public ResponseEntity<ContentDto> update(@PathVariable UUID id, @Valid @RequestBody ContentDto dto) {
        return contentService.update(id, dto)
            .map(ResponseEntity::ok)
            .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/{id}/publish")
    @PreAuthorize("@access.can('cms:content:publish')")
    public ResponseEntity<ContentDto> publish(@PathVariable UUID id) {
        return contentService.publish(id)
            .map(ResponseEntity::ok)
            .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/{id}/archive")
    @PreAuthorize("@access.can('cms:content:write')")
    public ResponseEntity<ContentDto> archive(@PathVariable UUID id) {
        return contentService.archive(id)
            .map(ResponseEntity::ok)
            .orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@access.can('cms:content:delete')")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        return contentService.delete(id)
            ? ResponseEntity.noContent().build()
            : ResponseEntity.notFound().build();
    }
}
