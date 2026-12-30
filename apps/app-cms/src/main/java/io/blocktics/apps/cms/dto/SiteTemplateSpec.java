package io.blocktics.apps.cms.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.ArrayList;
import java.util.List;

/**
 * Esquema JSON minimalista para una Plantilla de Sitio (Site Template).
 *
 * Ejemplo:
 * {
 *   "locale": "es",
 *   "publicPages": [
 *     { "title": "Inicio", "slug": "inicio", "columns": "100", "contentWidth": "wide", "published": true }
 *   ],
 *   "privatePages": [
 *     { "title": "Intranet", "slug": "intranet", "columns": "75-25", "published": true }
 *   ]
 * }
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class SiteTemplateSpec {

    private String locale = "es";
    private List<PageNode> publicPages = new ArrayList<>();
    private List<PageNode> privatePages = new ArrayList<>();

    public String getLocale() { return locale; }
    public void setLocale(String locale) { this.locale = locale; }

    public List<PageNode> getPublicPages() { return publicPages; }
    public void setPublicPages(List<PageNode> publicPages) {
        this.publicPages = publicPages != null ? publicPages : new ArrayList<>();
    }

    public List<PageNode> getPrivatePages() { return privatePages; }
    public void setPrivatePages(List<PageNode> privatePages) {
        this.privatePages = privatePages != null ? privatePages : new ArrayList<>();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class PageNode {
        private String title;
        private String slug;
        private String description;
        private String columns;       // anchos de la sección inicial, como en LayoutSectionDto: "100" | "67-33" | "50-50" ...
        private String contentWidth;  // "narrow" | "boxed" | "wide" | "full"
        private Boolean published = true;
        private List<PageNode> children = new ArrayList<>();

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }

        public String getSlug() { return slug; }
        public void setSlug(String slug) { this.slug = slug; }

        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }

        public String getColumns() { return columns; }
        public void setColumns(String columns) { this.columns = columns; }

        public String getContentWidth() { return contentWidth; }
        public void setContentWidth(String contentWidth) { this.contentWidth = contentWidth; }

        /** Solo lectura de plantillas de sitio guardadas cuando existían las plantillas de página. */
        public void setPageTemplate(String code) {
            if (code == null || columns != null) return;
            switch (code.trim()) {
                case "landing" -> { columns = "100"; contentWidth = "wide"; }
                case "article-sidebar" -> columns = "67-33";
                case "two-columns" -> columns = "50-50";
                case "portal-fluid" -> { columns = "75-25"; contentWidth = "full"; }
                default -> { }
            }
        }

        public Boolean getPublished() { return published; }
        public void setPublished(Boolean published) { this.published = published; }

        public List<PageNode> getChildren() { return children; }
        public void setChildren(List<PageNode> children) {
            this.children = children != null ? children : new ArrayList<>();
        }
    }
}
