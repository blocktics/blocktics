package io.blocktics.apps.cms.dto;

import io.blocktics.apps.cms.domain.Page;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.UUID;

public class PageDto {

    private UUID id;

    @NotBlank
    @Size(max = 500)
    private String title;

    @Size(max = 500)
    private String slug;

    @Size(max = 500)
    private String url;

    private String description;
    private String layoutData;
    private String seoData;

    private Page.PageStatus status;
    private Boolean isPublic;
    /** ADR-0057: permiso que exige la página privada; vacío = cualquier usuario con sesión. */
    private String accessPermission;
    /** Dónde se enlaza la página: both | header | footer | none (config.navPlacement). */
    private String navPlacement;
    private Boolean isPublished;
    private LocalDateTime publishedAt;

    private UUID siteId;
    private UUID instanceId;
    private UUID authorId;
    private UUID parentPageId;
    private UUID pageTypeId;
    private UUID templateId;
    private Integer orderIndex;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    // ── Factory ──────────────────────────────────────────────────────────────

    public static PageDto from(Page page) {
        PageDto dto = new PageDto();
        dto.id = page.getId();
        dto.title = page.getTitle();
        dto.slug = page.getSlug();
        dto.url = page.getUrl();
        dto.description = page.getDescription();
        dto.layoutData = page.getLayoutData();
        dto.seoData = page.getSeoData();
        dto.status = page.getStatus();
        dto.isPublic = page.getIsPublic();
        dto.accessPermission = page.getAccessPermission();
        dto.navPlacement = page.navPlacement();
        dto.isPublished = page.getIsPublished();
        dto.publishedAt = page.getPublishedAt();
        dto.siteId = page.getSiteId();
        dto.instanceId = page.getInstanceId();
        dto.authorId = page.getAuthorId();
        dto.parentPageId = page.getParentPage() != null ? page.getParentPage().getId() : null;
        dto.pageTypeId = page.getPageTypeId();
        dto.templateId = page.getTemplateId();
        dto.orderIndex = page.getOrderIndex();
        dto.createdAt = page.getCreatedAt();
        dto.updatedAt = page.getUpdatedAt();
        return dto;
    }

    // ── Getters / Setters ────────────────────────────────────────────────────

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getSlug() { return slug; }
    public void setSlug(String slug) { this.slug = slug; }

    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getLayoutData() { return layoutData; }
    public void setLayoutData(String layoutData) { this.layoutData = layoutData; }

    public String getSeoData() { return seoData; }
    public void setSeoData(String seoData) { this.seoData = seoData; }

    public Page.PageStatus getStatus() { return status; }
    public void setStatus(Page.PageStatus status) { this.status = status; }

    public String getNavPlacement() { return navPlacement; }
    public void setNavPlacement(String navPlacement) { this.navPlacement = navPlacement; }

    public String getAccessPermission() { return accessPermission; }
    public void setAccessPermission(String accessPermission) { this.accessPermission = accessPermission; }
    public Boolean getIsPublic() { return isPublic; }
    public void setIsPublic(Boolean isPublic) { this.isPublic = isPublic; }

    public Boolean getIsPublished() { return isPublished; }
    public void setIsPublished(Boolean isPublished) { this.isPublished = isPublished; }

    public LocalDateTime getPublishedAt() { return publishedAt; }
    public void setPublishedAt(LocalDateTime publishedAt) { this.publishedAt = publishedAt; }

    public UUID getSiteId() { return siteId; }
    public void setSiteId(UUID siteId) { this.siteId = siteId; }

    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }

    public UUID getAuthorId() { return authorId; }
    public void setAuthorId(UUID authorId) { this.authorId = authorId; }

    public UUID getParentPageId() { return parentPageId; }
    public void setParentPageId(UUID parentPageId) { this.parentPageId = parentPageId; }

    public UUID getPageTypeId() { return pageTypeId; }
    public void setPageTypeId(UUID pageTypeId) { this.pageTypeId = pageTypeId; }

    public UUID getTemplateId() { return templateId; }
    public void setTemplateId(UUID templateId) { this.templateId = templateId; }

    public Integer getOrderIndex() { return orderIndex; }
    public void setOrderIndex(Integer orderIndex) { this.orderIndex = orderIndex; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
