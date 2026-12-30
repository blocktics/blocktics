package io.blocktics.apps.cms.domain;

import io.blocktics.platform.persistence.BaseEntity;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "contents", indexes = {
    @Index(name = "idx_contents_page", columnList = "page_id"),
    @Index(name = "idx_contents_site", columnList = "site_id"),
    @Index(name = "idx_contents_instance_site", columnList = "instance_id,site_id"),
    @Index(name = "idx_contents_author", columnList = "author_id"),
    @Index(name = "idx_contents_instance", columnList = "instance_id"),
    @Index(name = "idx_contents_status", columnList = "status"),
    @Index(name = "idx_contents_archived", columnList = "archived")
})
public class Content extends BaseEntity {

    // UUID refs across module boundaries — no @ManyToOne to module-auth entities
    @Column(name = "author_id", nullable = false)
    private UUID authorId;

    @Column(name = "instance_id", nullable = false)
    private UUID instanceId;

    @Column(name = "site_id")
    private UUID siteId;

    // Within same module — @ManyToOne is fine
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "page_id")
    private Page page;

    @Column(name = "title", nullable = false, length = 500)
    private String title;

    @Column(name = "slug", length = 500)
    private String slug;

    @Column(name = "body", nullable = false, columnDefinition = "TEXT")
    private String body;

    @Column(name = "excerpt", columnDefinition = "TEXT")
    private String excerpt;

    @Column(name = "status", nullable = false, length = 50)
    @Enumerated(EnumType.STRING)
    private ContentStatus status = ContentStatus.DRAFT;

    @Column(name = "category", length = 100)
    private String category;

    @Column(name = "tags", length = 500)
    private String tags;

    @Column(name = "featured_image_url", length = 1000)
    private String featuredImageUrl;

    @Column(name = "seo_title", length = 200)
    private String seoTitle;

    @Column(name = "seo_description", columnDefinition = "TEXT")
    private String seoDescription;

    @Column(name = "seo_keywords", length = 500)
    private String seoKeywords;

    @Column(name = "published_at")
    private LocalDateTime publishedAt;

    @Column(name = "scheduled_publish_at")
    private LocalDateTime scheduledPublishAt;

    /** Vigencia en el sitio (RULE-CONTENT-007): días incluidos; sin fechas, siempre visible. */
    @Column(name = "visible_from")
    private LocalDate visibleFrom;

    @Column(name = "visible_until")
    private LocalDate visibleUntil;

    @Column(name = "visible_yearly", nullable = false)
    private boolean visibleYearly;

    @Column(name = "rejection_reason", columnDefinition = "TEXT")
    private String rejectionReason;

    @Column(name = "review_notes", columnDefinition = "TEXT")
    private String reviewNotes;

    @Column(name = "archived", nullable = false)
    private Boolean archived = false;

    // Versión de contenido (distinto del @Version de BaseEntity que es para optimistic locking)
    @Column(name = "content_version", nullable = false)
    private Integer contentVersion = 1;

    @Column(name = "word_count")
    private Integer wordCount;

    @Column(name = "reading_time_minutes")
    private Integer readingTimeMinutes;

    @Column(name = "structure_id")
    private UUID structureId;

    @Column(name = "template_id")
    private UUID templateId;

    @Column(name = "order_index")
    private Integer orderIndex = 0;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "data", columnDefinition = "jsonb")
    private Map<String, Object> data;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", columnDefinition = "jsonb")
    private Map<String, Object> metadata;

    // ── Lifecycle ────────────────────────────────────────────────────────────

    @PrePersist
    @PreUpdate
    public void updateComputedFields() {
        if (this.body != null) {
            this.wordCount = this.body.trim().split("\\s+").length;
            this.readingTimeMinutes = Math.max(1, this.wordCount / 200);
        }
        if (this.title != null && this.slug == null) {
            this.slug = generateSlug(this.title);
        }
    }

    private String generateSlug(String title) {
        return title.toLowerCase()
            .replaceAll("[^a-z0-9\\s-]", "")
            .replaceAll("\\s+", "-")
            .replaceAll("-+", "-")
            .trim();
    }

    // ── Business methods ─────────────────────────────────────────────────────

    public VisibilityWindow visibilityWindow() {
        return new VisibilityWindow(visibleFrom, visibleUntil, visibleYearly);
    }

    public void applyVisibility(VisibilityWindow window) {
        this.visibleFrom = window.from();
        this.visibleUntil = window.until();
        this.visibleYearly = window.yearly();
    }

    /** Publicado y dentro de sus fechas: lo que ve un visitante. */
    public boolean isShownToVisitors() {
        return status == ContentStatus.PUBLISHED && visibilityWindow().visibleToday();
    }

    public void publish() {
        this.status = ContentStatus.PUBLISHED;
        this.publishedAt = LocalDateTime.now();
        this.contentVersion++;
    }

    public void archive() {
        this.status = ContentStatus.ARCHIVED;
        this.archived = true;
    }

    // ── Getters / Setters ────────────────────────────────────────────────────

    public UUID getAuthorId() { return authorId; }
    public void setAuthorId(UUID authorId) { this.authorId = authorId; }

    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }

    public UUID getSiteId() { return siteId; }
    public void setSiteId(UUID siteId) { this.siteId = siteId; }

    public Page getPage() { return page; }
    public void setPage(Page page) { this.page = page; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getSlug() { return slug; }
    public void setSlug(String slug) { this.slug = slug; }

    public String getBody() { return body; }
    public void setBody(String body) { this.body = body; }

    public String getExcerpt() { return excerpt; }
    public void setExcerpt(String excerpt) { this.excerpt = excerpt; }

    public ContentStatus getStatus() { return status; }
    public void setStatus(ContentStatus status) { this.status = status; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public String getTags() { return tags; }
    public void setTags(String tags) { this.tags = tags; }

    public String getFeaturedImageUrl() { return featuredImageUrl; }
    public void setFeaturedImageUrl(String url) { this.featuredImageUrl = url; }

    public String getSeoTitle() { return seoTitle; }
    public void setSeoTitle(String seoTitle) { this.seoTitle = seoTitle; }

    public String getSeoDescription() { return seoDescription; }
    public void setSeoDescription(String seoDescription) { this.seoDescription = seoDescription; }

    public String getSeoKeywords() { return seoKeywords; }
    public void setSeoKeywords(String seoKeywords) { this.seoKeywords = seoKeywords; }

    public LocalDateTime getPublishedAt() { return publishedAt; }
    public void setPublishedAt(LocalDateTime publishedAt) { this.publishedAt = publishedAt; }

    public LocalDateTime getScheduledPublishAt() { return scheduledPublishAt; }
    public void setScheduledPublishAt(LocalDateTime dt) { this.scheduledPublishAt = dt; }

    public String getRejectionReason() { return rejectionReason; }
    public void setRejectionReason(String rejectionReason) { this.rejectionReason = rejectionReason; }

    public String getReviewNotes() { return reviewNotes; }
    public void setReviewNotes(String reviewNotes) { this.reviewNotes = reviewNotes; }

    public Boolean getArchived() { return archived; }
    public void setArchived(Boolean archived) { this.archived = archived; }

    public Integer getContentVersion() { return contentVersion; }
    public void setContentVersion(Integer contentVersion) { this.contentVersion = contentVersion; }

    public Integer getWordCount() { return wordCount; }
    public void setWordCount(Integer wordCount) { this.wordCount = wordCount; }

    public Integer getReadingTimeMinutes() { return readingTimeMinutes; }
    public void setReadingTimeMinutes(Integer readingTimeMinutes) { this.readingTimeMinutes = readingTimeMinutes; }

    public UUID getStructureId() { return structureId; }
    public void setStructureId(UUID structureId) { this.structureId = structureId; }

    public UUID getTemplateId() { return templateId; }
    public void setTemplateId(UUID templateId) { this.templateId = templateId; }

    public Integer getOrderIndex() { return orderIndex; }
    public void setOrderIndex(Integer orderIndex) { this.orderIndex = orderIndex; }

    public Map<String, Object> getData() { return data; }
    public void setData(Map<String, Object> data) { this.data = data; }

    public Map<String, Object> getMetadata() { return metadata; }
    public void setMetadata(Map<String, Object> metadata) { this.metadata = metadata; }

    public enum ContentStatus {
        DRAFT, REVIEW, APPROVED, PUBLISHED, ARCHIVED, REJECTED
    }
}
