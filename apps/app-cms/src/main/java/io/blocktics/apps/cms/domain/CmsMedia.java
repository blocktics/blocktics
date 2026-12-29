package io.blocktics.apps.cms.domain;

import io.blocktics.platform.persistence.BaseEntity;
import jakarta.persistence.*;

import java.util.UUID;

/** Archivo de la biblioteca de Documentos y Multimedia (ADR-0035 / ADR-0056 / ADR-0059). El binario vive en MediaStorage (SeaweedFS/S3 o disco); aquí van sus metadatos. */
@Entity
@Table(name = "cms_media", indexes = {
    @Index(name = "idx_cms_media_instance_site", columnList = "instance_id, site_id"),
    @Index(name = "idx_cms_media_instance_type", columnList = "instance_id, media_type"),
    @Index(name = "idx_cms_media_source_key", columnList = "instance_id, source_key")
})
public class CmsMedia extends BaseEntity {

    public enum MediaType {
        IMAGE,
        DOCUMENT,
        VIDEO
    }

    /** Nivel de acceso al archivo en /cms/media/... (ADR-0057 / ADR-0059). */
    public enum Visibility {
        PUBLIC,
        AUTHENTICATED,
        RESTRICTED
    }

    @Column(name = "instance_id", nullable = false)
    private UUID instanceId;

    @Column(name = "site_id")
    private UUID siteId;

    @Enumerated(EnumType.STRING)
    @Column(name = "media_type", nullable = false, length = 20)
    private MediaType mediaType = MediaType.IMAGE;

    @Column(name = "source_key", length = 255)
    private String sourceKey;

    @Column(name = "checksum_sha256", length = 64)
    private String checksumSha256;

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @Column(name = "storage_path", nullable = false, length = 500)
    private String storagePath;

    @Column(name = "url", nullable = false, length = 500)
    private String url;

    @Column(name = "mime_type", nullable = false, length = 100)
    private String mimeType;

    @Column(name = "size_bytes", nullable = false)
    private Long sizeBytes;

    @Column(name = "width")
    private Integer width;

    @Column(name = "height")
    private Integer height;

    @Column(name = "alt_text", length = 300)
    private String altText;

    @Enumerated(EnumType.STRING)
    @Column(name = "visibility", nullable = false, length = 20)
    private Visibility visibility = Visibility.PUBLIC;

    @Column(name = "required_permission", length = 120)
    private String requiredPermission;

    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }
    public UUID getSiteId() { return siteId; }
    public void setSiteId(UUID siteId) { this.siteId = siteId; }
    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }
    public String getStoragePath() { return storagePath; }
    public void setStoragePath(String storagePath) { this.storagePath = storagePath; }
    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }
    public String getMimeType() { return mimeType; }
    public void setMimeType(String mimeType) { this.mimeType = mimeType; }
    public Long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(Long sizeBytes) { this.sizeBytes = sizeBytes; }
    public Integer getWidth() { return width; }
    public void setWidth(Integer width) { this.width = width; }
    public Integer getHeight() { return height; }
    public void setHeight(Integer height) { this.height = height; }
    public String getAltText() { return altText; }
    public void setAltText(String altText) { this.altText = altText; }
    public MediaType getMediaType() { return mediaType != null ? mediaType : MediaType.IMAGE; }
    public void setMediaType(MediaType mediaType) { this.mediaType = mediaType != null ? mediaType : MediaType.IMAGE; }
    public String getSourceKey() { return sourceKey; }
    public void setSourceKey(String sourceKey) { this.sourceKey = sourceKey; }
    public String getChecksumSha256() { return checksumSha256; }
    public void setChecksumSha256(String checksumSha256) { this.checksumSha256 = checksumSha256; }
    public boolean isImage() { return getMediaType() == MediaType.IMAGE; }
    public boolean isDocument() { return getMediaType() == MediaType.DOCUMENT; }
    public boolean isVideo() { return getMediaType() == MediaType.VIDEO; }
    public Visibility getVisibility() { return visibility != null ? visibility : Visibility.PUBLIC; }
    public void setVisibility(Visibility visibility) { this.visibility = visibility != null ? visibility : Visibility.PUBLIC; }
    public String getRequiredPermission() { return requiredPermission; }
    public void setRequiredPermission(String requiredPermission) { this.requiredPermission = requiredPermission; }
    public boolean isPublic() { return getVisibility() == Visibility.PUBLIC; }
}
