package io.blocktics.apps.cms.api;

import io.blocktics.apps.cms.domain.ContentTranslation;
import io.blocktics.apps.cms.domain.PageTranslation;
import io.blocktics.apps.cms.service.CmsI18nService;
import io.blocktics.platform.api.PlatformAPI;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/cms/admin")
public class CmsTranslationApiController {

    private final CmsI18nService i18nService;
    private final PlatformAPI platformAPI;

    public CmsTranslationApiController(CmsI18nService i18nService, PlatformAPI platformAPI) {
        this.i18nService = i18nService;
        this.platformAPI = platformAPI;
    }

    @GetMapping("/pages/{pageId}/translations")
    @PreAuthorize("@access.can('cms:pages:read')")
    public List<PageTranslationDto> listPageTranslations(@PathVariable UUID pageId) {
        return i18nService.listPageTranslations(pageId).stream().map(PageTranslationDto::from).toList();
    }

    @PutMapping("/pages/{pageId}/translations/{locale}")
    @PreAuthorize("@access.can('cms:pages:write')")
    public PageTranslationDto savePageTranslation(
            @PathVariable UUID pageId,
            @PathVariable String locale,
            @Valid @RequestBody SavePageTranslationRequest req
    ) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        return PageTranslationDto.from(i18nService.savePageTranslation(
                instanceId, pageId, locale, req.title(), req.description(), req.layoutData(), req.seoData()
        ));
    }

    @GetMapping("/contents/{contentId}/translations")
    @PreAuthorize("@access.can('cms:contents:read')")
    public List<ContentTranslationDto> listContentTranslations(@PathVariable UUID contentId) {
        return i18nService.listContentTranslations(contentId).stream().map(ContentTranslationDto::from).toList();
    }

    @PutMapping("/contents/{contentId}/translations/{locale}")
    @PreAuthorize("@access.can('cms:contents:write')")
    public ContentTranslationDto saveContentTranslation(
            @PathVariable UUID contentId,
            @PathVariable String locale,
            @Valid @RequestBody SaveContentTranslationRequest req
    ) {
        UUID instanceId = platformAPI.currentTenant().instanceId();
        return ContentTranslationDto.from(i18nService.saveContentTranslation(
                instanceId, contentId, locale, req.title(), req.summary(), req.body(), req.data()
        ));
    }

    public record PageTranslationDto(UUID id, String locale, String title, String description, String layoutData, String seoData) {
        static PageTranslationDto from(PageTranslation t) {
            return new PageTranslationDto(t.getId(), t.getLocale(), t.getTitle(), t.getDescription(), t.getLayoutData(), t.getSeoData());
        }
    }

    public record ContentTranslationDto(UUID id, String locale, String title, String summary, String body,
                                        java.util.Map<String, Object> data) {
        static ContentTranslationDto from(ContentTranslation t) {
            return new ContentTranslationDto(t.getId(), t.getLocale(), t.getTitle(), t.getSummary(), t.getBody(), t.getData());
        }
    }

    public record SavePageTranslationRequest(
            @NotBlank @Size(max = 255) String title,
            @Size(max = 2000) String description,
            String layoutData,
            String seoData
    ) {}

    public record SaveContentTranslationRequest(
            @NotBlank @Size(max = 255) String title,
            @Size(max = 2000) String summary,
            String body,
            java.util.Map<String, Object> data
    ) {}
}
