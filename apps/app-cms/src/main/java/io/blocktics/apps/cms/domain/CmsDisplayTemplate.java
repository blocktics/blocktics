package io.blocktics.apps.cms.domain;

import io.blocktics.platform.persistence.BaseEntity;
import jakarta.persistence.*;

import java.util.UUID;

/**
 * Plantilla de visualización (ADT — Application Display Template) para un widget de página CMS.
 * Permite editar el HTML + Tailwind + Alpine.js de un widget (navegación, breadcrumbs, hero, footer, etc.)
 * desde el panel admin, scoped a la instancia y opcionalmente a un sitio específico.
 */
@Entity
@Table(name = "cms_display_templates", indexes = {
    @Index(name = "idx_cms_display_templates_instance_widget", columnList = "instance_id, widget_code"),
    @Index(name = "idx_cms_display_templates_site", columnList = "site_id")
})
public class CmsDisplayTemplate extends BaseEntity {

    @Column(name = "instance_id", nullable = false)
    private UUID instanceId;

    @Column(name = "site_id")
    private UUID siteId;

    @Column(name = "widget_code", nullable = false, length = 100)
    private String widgetCode;

    @Column(name = "code", nullable = false, length = 100)
    private String code;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "template_body", nullable = false, columnDefinition = "TEXT")
    private String templateBody;

    @Column(name = "is_default", nullable = false)
    private Boolean isDefault = false;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }

    public UUID getSiteId() { return siteId; }
    public void setSiteId(UUID siteId) { this.siteId = siteId; }

    public String getWidgetCode() { return widgetCode; }
    public void setWidgetCode(String widgetCode) { this.widgetCode = widgetCode; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getTemplateBody() { return templateBody; }
    public void setTemplateBody(String templateBody) { this.templateBody = templateBody; }

    public Boolean getIsDefault() { return isDefault; }
    public void setIsDefault(Boolean isDefault) { this.isDefault = isDefault; }

    public Boolean getIsActive() { return isActive; }
    public void setIsActive(Boolean isActive) { this.isActive = isActive; }
}
