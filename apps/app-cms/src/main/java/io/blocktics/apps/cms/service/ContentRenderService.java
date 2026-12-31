package io.blocktics.apps.cms.service;

import io.blocktics.apps.cms.domain.Content;
import io.blocktics.apps.cms.domain.ContentStructure;
import io.blocktics.apps.cms.domain.ContentTemplate;
import io.blocktics.apps.cms.security.CmsHtmlSanitizer;
import io.blocktics.apps.cms.web.CmsChromeLabels;
import io.blocktics.apps.cms.widget.AdtTemplateEngine;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Renderiza un {@link Content} estructurado combinando sus datos JSON ({@code content.data})
 * con su {@link ContentTemplate} mediante {@link AdtTemplateEngine} (seguro contra SSTI/RCE).
 */
@Service
public class ContentRenderService {

    private final ContentTemplateService contentTemplateService;
    private final ContentStructureService contentStructureService;
    private final AdtTemplateEngine templateEngine;

    public ContentRenderService(ContentTemplateService contentTemplateService,
                                ContentStructureService contentStructureService,
                                AdtTemplateEngine templateEngine) {
        this.contentTemplateService = contentTemplateService;
        this.contentStructureService = contentStructureService;
        this.templateEngine = templateEngine;
    }

    /**
     * Renderiza un contenido. Si tiene estructura y plantilla asociada, evalúa la plantilla
     * con los datos estructurados; en caso contrario retorna el {@code body} clásico.
     */
    public String renderContent(Content content) {
        return CmsHtmlSanitizer.sanitizeHtml(renderContentUnsafe(content, null));
    }

    /**
     * Renderiza un contenido en el idioma de {@code translation}: usa sus campos traducidos
     * ({@code data}), su título y su cuerpo cuando los tiene; lo que falte sale del contenido base.
     * Con {@code translation == null} equivale a {@link #renderContent(Content)}.
     */
    public String renderContent(Content content, io.blocktics.apps.cms.domain.ContentTranslation translation) {
        return CmsHtmlSanitizer.sanitizeHtml(renderContentUnsafe(content, translation));
    }

    private String renderContentUnsafe(Content content, io.blocktics.apps.cms.domain.ContentTranslation tr) {
        if (content == null) {
            return "";
        }
        String body = tr != null && tr.getBody() != null && !tr.getBody().isBlank() ? tr.getBody() : content.getBody();
        if (content.getStructureId() == null && content.getTemplateId() == null) {
            return body != null ? body : "";
        }

        Optional<ContentTemplate> templateOpt = contentTemplateService.resolveTemplateForContent(
            content.getInstanceId(),
            content.getSiteId(),
            content.getStructureId(),
            content.getTemplateId()
        );
        if (templateOpt.isEmpty()) {
            return body != null ? body : "";
        }

        Map<String, Object> ctx = buildContext(content, tr);
        return templateEngine.render(templateOpt.get().getTemplateBody(), ctx);
    }

    /**
     * Renderiza una vista previa de una plantilla HTML usando datos de ejemplo generados
     * automáticamente desde su estructura asociada.
     */
    public String renderPreview(ContentStructure structure, String templateBody) {
        if (templateBody == null || templateBody.isBlank()) {
            return "";
        }
        Map<String, Object> sampleData = contentStructureService.generateSampleData(structure);
        Map<String, Object> ctx = new HashMap<>(sampleData);
        ctx.put("data", sampleData);
        ctx.putIfAbsent("labels", CmsChromeLabels.forLocale(null));

        Map<String, Object> meta = new HashMap<>();
        meta.put("title", structure != null ? "Ejemplo: " + structure.getName() : "Contenido de ejemplo");
        meta.put("slug", "contenido-ejemplo");
        meta.put("excerpt", "Extracto de ejemplo para vista previa");
        meta.put("category", "General");
        meta.put("tags", "demo, vista-previa");
        ctx.put("content", meta);

        return CmsHtmlSanitizer.sanitizeHtml(templateEngine.render(templateBody, ctx));
    }

    private Map<String, Object> buildContext(Content content, io.blocktics.apps.cms.domain.ContentTranslation tr) {
        Map<String, Object> data = new HashMap<>(content.getData() != null ? content.getData() : Collections.emptyMap());
        if (tr != null && tr.getData() != null) data.putAll(tr.getData());
        Map<String, Object> ctx = new HashMap<>(data);
        ctx.put("data", data);
        ctx.putIfAbsent("labels", CmsChromeLabels.forLocale(tr != null ? tr.getLocale() : null));

        Map<String, Object> meta = new HashMap<>();
        meta.put("id", content.getId() != null ? content.getId().toString() : "");
        String title = tr != null && tr.getTitle() != null && !tr.getTitle().isBlank() ? tr.getTitle() : content.getTitle();
        meta.put("title", title != null ? title : "");
        meta.put("slug", content.getSlug() != null ? content.getSlug() : "");
        String excerpt = tr != null && tr.getSummary() != null && !tr.getSummary().isBlank() ? tr.getSummary() : content.getExcerpt();
        meta.put("excerpt", excerpt != null ? excerpt : "");
        String category = CmsI18nService.categoryLabel(content, tr);
        meta.put("category", category != null ? category : "");
        meta.put("tags", content.getTags() != null ? content.getTags() : "");
        meta.put("featuredImageUrl", content.getFeaturedImageUrl() != null ? content.getFeaturedImageUrl() : "");
        meta.put("publishedAt", content.getPublishedAt() != null ? content.getPublishedAt().toString() : "");
        ctx.put("content", meta);

        return ctx;
    }
}
