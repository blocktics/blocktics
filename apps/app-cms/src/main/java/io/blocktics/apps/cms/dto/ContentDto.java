package io.blocktics.apps.cms.dto;

import io.blocktics.apps.cms.domain.Content;
import io.blocktics.apps.cms.domain.VisibilityWindow;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

public class ContentDto {

    private UUID id;

    @NotBlank
    @Size(max = 500)
    private String title;

    @Size(max = 500)
    private String slug;

    private String body;

    private String excerpt;
    private Content.ContentStatus status;
    private String category;
    private String tags;
    private String featuredImageUrl;

    private String seoTitle;
    private String seoDescription;
    private String seoKeywords;

    private LocalDateTime publishedAt;

    // Vigencia en el sitio (RULE-CONTENT-007)
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate visibleFrom;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate visibleUntil;
    private Boolean visibleYearly;

    private Boolean archived;
    private Integer contentVersion;
    private Integer wordCount;
    private Integer readingTimeMinutes;

    private UUID instanceId;
    private UUID siteId;
    private UUID authorId;
    private UUID pageId;
    private UUID structureId;
    private UUID templateId;
    private Map<String, Object> data;
    private String dataJson;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    // ── Factory ──────────────────────────────────────────────────────────────

    public static ContentDto from(Content content) {
        ContentDto dto = new ContentDto();
        dto.id = content.getId();
        dto.title = content.getTitle();
        dto.slug = content.getSlug();
        dto.body = content.getBody();
        dto.excerpt = content.getExcerpt();
        dto.status = content.getStatus();
        dto.category = content.getCategory();
        dto.tags = content.getTags();
        dto.featuredImageUrl = content.getFeaturedImageUrl();
        dto.seoTitle = content.getSeoTitle();
        dto.seoDescription = content.getSeoDescription();
        dto.seoKeywords = content.getSeoKeywords();
        dto.publishedAt = content.getPublishedAt();
        VisibilityWindow window = content.visibilityWindow();
        dto.visibleFrom = window.from();
        dto.visibleUntil = window.until();
        dto.visibleYearly = window.yearly();
        dto.archived = content.getArchived();
        dto.contentVersion = content.getContentVersion();
        dto.wordCount = content.getWordCount();
        dto.readingTimeMinutes = content.getReadingTimeMinutes();
        dto.instanceId = content.getInstanceId();
        dto.siteId = content.getSiteId();
        dto.authorId = content.getAuthorId();
        dto.pageId = content.getPage() != null ? content.getPage().getId() : null;
        dto.structureId = content.getStructureId();
        dto.templateId = content.getTemplateId();
        dto.data = content.getData();
        dto.createdAt = content.getCreatedAt();
        dto.updatedAt = content.getUpdatedAt();
        return dto;
    }

    // ── Getters / Setters ────────────────────────────────────────────────────

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getSlug() { return slug; }
    public void setSlug(String slug) { this.slug = slug; }

    public String getBody() { return body; }
    public void setBody(String body) { this.body = body; }

    public String getExcerpt() { return excerpt; }
    public void setExcerpt(String excerpt) { this.excerpt = excerpt; }

    public Content.ContentStatus getStatus() { return status; }
    public void setStatus(Content.ContentStatus status) { this.status = status; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public String getTags() { return tags; }
    public void setTags(String tags) { this.tags = tags; }

    public String getFeaturedImageUrl() { return featuredImageUrl; }
    public void setFeaturedImageUrl(String featuredImageUrl) { this.featuredImageUrl = featuredImageUrl; }

    public String getSeoTitle() { return seoTitle; }
    public void setSeoTitle(String seoTitle) { this.seoTitle = seoTitle; }

    public String getSeoDescription() { return seoDescription; }
    public void setSeoDescription(String seoDescription) { this.seoDescription = seoDescription; }

    public String getSeoKeywords() { return seoKeywords; }
    public void setSeoKeywords(String seoKeywords) { this.seoKeywords = seoKeywords; }

    public LocalDateTime getPublishedAt() { return publishedAt; }
    public void setPublishedAt(LocalDateTime publishedAt) { this.publishedAt = publishedAt; }

    public LocalDate getVisibleFrom() { return visibleFrom; }
    public void setVisibleFrom(LocalDate visibleFrom) { this.visibleFrom = visibleFrom; }

    public LocalDate getVisibleUntil() { return visibleUntil; }
    public void setVisibleUntil(LocalDate visibleUntil) { this.visibleUntil = visibleUntil; }

    public Boolean getVisibleYearly() { return visibleYearly; }
    public void setVisibleYearly(Boolean visibleYearly) { this.visibleYearly = visibleYearly; }

    /** Sin prefijo {@code get} para que no salga en la API. */
    public VisibilityWindow visibilityWindow() {
        return new VisibilityWindow(visibleFrom, visibleUntil, Boolean.TRUE.equals(visibleYearly));
    }

    public Boolean getArchived() { return archived; }
    public void setArchived(Boolean archived) { this.archived = archived; }

    public Integer getContentVersion() { return contentVersion; }
    public void setContentVersion(Integer contentVersion) { this.contentVersion = contentVersion; }

    public Integer getWordCount() { return wordCount; }
    public void setWordCount(Integer wordCount) { this.wordCount = wordCount; }

    public Integer getReadingTimeMinutes() { return readingTimeMinutes; }
    public void setReadingTimeMinutes(Integer readingTimeMinutes) { this.readingTimeMinutes = readingTimeMinutes; }

    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }

    public UUID getSiteId() { return siteId; }
    public void setSiteId(UUID siteId) { this.siteId = siteId; }

    public UUID getAuthorId() { return authorId; }
    public void setAuthorId(UUID authorId) { this.authorId = authorId; }

    public UUID getPageId() { return pageId; }
    public void setPageId(UUID pageId) { this.pageId = pageId; }

    public UUID getStructureId() { return structureId; }
    public void setStructureId(UUID structureId) { this.structureId = structureId; }

    public UUID getTemplateId() { return templateId; }
    public void setTemplateId(UUID templateId) { this.templateId = templateId; }

    public Map<String, Object> getData() { return data; }
    public void setData(Map<String, Object> data) { this.data = data; }

    public String getDataJson() { return dataJson; }
    public void setDataJson(String dataJson) { this.dataJson = dataJson; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
