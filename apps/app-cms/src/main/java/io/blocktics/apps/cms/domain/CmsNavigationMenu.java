package io.blocktics.apps.cms.domain;

import io.blocktics.platform.persistence.BaseEntity;
import jakarta.persistence.*;

import java.util.UUID;

/**
 * Menú de navegación personalizado jerárquico (estilo Liferay Navigation Menus).
 * Permite combinar enlaces a páginas por {@code pageSlug}, rutas internas, URLs externas y submenús.
 */
@Entity
@Table(name = "cms_navigation_menus", indexes = {
    @Index(name = "idx_cms_nav_menus_instance_site", columnList = "instance_id, site_id")
})
public class CmsNavigationMenu extends BaseEntity {

    @Column(name = "instance_id", nullable = false)
    private UUID instanceId;

    @Column(name = "site_id")
    private UUID siteId;

    @Column(name = "code", nullable = false, length = 100)
    private String code;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "items_json", nullable = false, columnDefinition = "TEXT")
    private String itemsJson = "[]";

    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }

    public UUID getSiteId() { return siteId; }
    public void setSiteId(UUID siteId) { this.siteId = siteId; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getItemsJson() { return itemsJson; }
    public void setItemsJson(String itemsJson) { this.itemsJson = itemsJson; }

    public Boolean getIsActive() { return isActive; }
    public void setIsActive(Boolean isActive) { this.isActive = isActive; }
}
