package io.blocktics.apps.cms.domain;

import jakarta.persistence.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "content_versions")
public class ContentVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "content_id", nullable = false)
    private Content content;

    @Column(name = "version_number", nullable = false)
    private Integer versionNumber;

    @Column(length = 500)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String body;

    @Column(columnDefinition = "TEXT")
    private String excerpt;

    @Column(length = 50)
    private String status;

    @Column(length = 100)
    private String category;

    @Column(length = 500)
    private String tags;

    @Column(length = 200)
    private String seoTitle;

    @Column(columnDefinition = "TEXT")
    private String seoDescription;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(columnDefinition = "TEXT")
    private String comment;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void prePersist() {
        this.createdAt = LocalDateTime.now();
    }

    public static ContentVersion snapshot(Content content, UUID createdBy, String comment) {
        ContentVersion v = new ContentVersion();
        v.content = content;
        v.versionNumber = content.getContentVersion();
        v.title = content.getTitle();
        v.body = content.getBody();
        v.excerpt = content.getExcerpt();
        v.status = content.getStatus().name();
        v.category = content.getCategory();
        v.tags = content.getTags();
        v.seoTitle = content.getSeoTitle();
        v.seoDescription = content.getSeoDescription();
        v.createdBy = createdBy;
        v.comment = comment;
        return v;
    }

    public UUID getId() { return id; }
    public Content getContent() { return content; }
    public Integer getVersionNumber() { return versionNumber; }
    public String getTitle() { return title; }
    public String getBody() { return body; }
    public String getExcerpt() { return excerpt; }
    public String getStatus() { return status; }
    public String getCategory() { return category; }
    public String getTags() { return tags; }
    public String getSeoTitle() { return seoTitle; }
    public String getSeoDescription() { return seoDescription; }
    public UUID getCreatedBy() { return createdBy; }
    public String getComment() { return comment; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
