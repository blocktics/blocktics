package io.blocktics.apps.cms.domain;

import io.blocktics.platform.persistence.BaseEntity;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "pages", indexes = {
    @Index(name = "idx_pages_site", columnList = "site_id"),
    @Index(name = "idx_pages_parent", columnList = "parent_page_id"),
    @Index(name = "idx_pages_status", columnList = "status"),
    @Index(name = "idx_pages_instance", columnList = "instance_id"),
    @Index(name = "idx_pages_site_slug", columnList = "site_id,slug")
})
public class Page extends BaseEntity {

    @Column(name = "site_id")
    private UUID siteId;

    @Column(name = "author_id", nullable = false)
    private UUID authorId;

    @Column(name = "instance_id", nullable = false)
    private UUID instanceId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_page_id")
    private Page parentPage;

    @Column(name = "page_type_id")
    private UUID pageTypeId;

    @Column(name = "title", nullable = false, length = 500)
    private String title;

    @Column(name = "url", length = 500)
    private String url;

    @Column(name = "slug", length = 500)
    private String slug;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "is_public", nullable = false)
    private Boolean isPublic = false;

    /**
     * ADR-0057: permiso que exige la página privada, mirado en el sitio de la página
     * (p. ej. {@code objects:pedido:read}). {@code null} = cualquier usuario con sesión.
     */
    @Column(name = "access_permission", length = 150)
    private String accessPermission;

    @Column(name = "is_published", nullable = false)
    private Boolean isPublished = false;

    @Column(name = "published_at")
    private LocalDateTime publishedAt;

    @Column(name = "template_id")
    private UUID templateId;

    @Column(name = "structure_id")
    private UUID structureId;

    @Column(name = "layout_data", columnDefinition = "TEXT")
    private String layoutData;

    @Column(name = "seo_data", columnDefinition = "TEXT")
    private String seoData;

    @Column(name = "order_index", nullable = false)
    private Integer orderIndex = 0;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", columnDefinition = "jsonb")
    private Map<String, Object> metadata;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "config", columnDefinition = "jsonb")
    private Map<String, Object> config;

    @Column(name = "status", nullable = false, length = 50)
    @Enumerated(EnumType.STRING)
    private PageStatus status = PageStatus.DRAFT;

    // ── Getters / Setters ────────────────────────────────────────────────────

    public UUID getSiteId() { return siteId; }
    public void setSiteId(UUID siteId) { this.siteId = siteId; }

    public UUID getAuthorId() { return authorId; }
    public void setAuthorId(UUID authorId) { this.authorId = authorId; }

    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }

    public Page getParentPage() { return parentPage; }
    public void setParentPage(Page parentPage) { this.parentPage = parentPage; }

    public UUID getPageTypeId() { return pageTypeId; }
    public void setPageTypeId(UUID pageTypeId) { this.pageTypeId = pageTypeId; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }

    public String getSlug() { return slug; }
    public void setSlug(String slug) { this.slug = slug; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getAccessPermission() { return accessPermission; }
    public void setAccessPermission(String accessPermission) {
        this.accessPermission = accessPermission == null || accessPermission.isBlank() ? null : accessPermission.trim();
    }
    public Boolean getIsPublic() { return isPublic; }
    public void setIsPublic(Boolean isPublic) { this.isPublic = isPublic; }

    public Boolean getIsPublished() { return isPublished; }
    public void setIsPublished(Boolean isPublished) { this.isPublished = isPublished; }

    public LocalDateTime getPublishedAt() { return publishedAt; }
    public void setPublishedAt(LocalDateTime publishedAt) { this.publishedAt = publishedAt; }

    public UUID getTemplateId() { return templateId; }
    public void setTemplateId(UUID templateId) { this.templateId = templateId; }

    public UUID getStructureId() { return structureId; }
    public void setStructureId(UUID structureId) { this.structureId = structureId; }

    public String getLayoutData() { return layoutData; }
    public void setLayoutData(String layoutData) { this.layoutData = layoutData; }

    public String getSeoData() { return seoData; }
    public void setSeoData(String seoData) { this.seoData = seoData; }

    public Integer getOrderIndex() { return orderIndex; }
    public void setOrderIndex(Integer orderIndex) { this.orderIndex = orderIndex; }

    public Map<String, Object> getMetadata() { return metadata; }
    public void setMetadata(Map<String, Object> metadata) { this.metadata = metadata; }

    public Map<String, Object> getConfig() { return config; }
    public void setConfig(Map<String, Object> config) { this.config = config; }

    /** Dónde se enlaza la página en el chrome del sitio ({@code config.navPlacement}). */
    public static final java.util.List<String> NAV_PLACEMENTS = java.util.List.of("both", "header", "footer", "none");

    /** {@code both} (por defecto) | {@code header} | {@code footer} | {@code none}. */
    public String navPlacement() {
        Object raw = config != null ? config.get("navPlacement") : null;
        return normalizeNavPlacement(raw != null ? raw.toString() : null);
    }

    public static String normalizeNavPlacement(String raw) {
        String v = raw == null ? "" : raw.trim().toLowerCase(java.util.Locale.ROOT);
        return NAV_PLACEMENTS.contains(v) ? v : "both";
    }

    public boolean showInHeader() {
        String p = navPlacement();
        return "both".equals(p) || "header".equals(p);
    }

    public boolean showInFooter() {
        String p = navPlacement();
        return "both".equals(p) || "footer".equals(p);
    }

    /** Guarda la ubicación en {@code config} (el valor por defecto {@code both} no se guarda). */
    public void setNavPlacement(String placement) {
        String v = normalizeNavPlacement(placement);
        java.util.Map<String, Object> cfg = config != null ? new java.util.LinkedHashMap<>(config) : new java.util.LinkedHashMap<>();
        if ("both".equals(v)) cfg.remove("navPlacement"); else cfg.put("navPlacement", v);
        this.config = cfg.isEmpty() ? null : cfg;
    }

    public PageStatus getStatus() { return status; }
    public void setStatus(PageStatus status) { this.status = status; }

    public void publish() {
        this.status = PageStatus.PUBLISHED;
        this.isPublished = true;
        this.publishedAt = LocalDateTime.now();
    }

    public void archive() {
        this.status = PageStatus.ARCHIVED;
        this.isPublished = false;
    }

    public enum PageStatus { DRAFT, PUBLISHED, ARCHIVED }
}
