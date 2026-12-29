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
 *     { "title": "Inicio", "slug": "inicio", "pageTemplate": "landing", "published": true }
 *   ],
 *   "privatePages": [
 *     { "title": "Intranet", "slug": "intranet", "pageTemplate": "portal-fluid", "published": true }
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
        private String pageTemplate;
        private Boolean published = true;
        private List<PageNode> children = new ArrayList<>();

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }

        public String getSlug() { return slug; }
        public void setSlug(String slug) { this.slug = slug; }

        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }

        public String getPageTemplate() { return pageTemplate; }
        public void setPageTemplate(String pageTemplate) { this.pageTemplate = pageTemplate; }

        public Boolean getPublished() { return published; }
        public void setPublished(Boolean published) { this.published = published; }

        public List<PageNode> getChildren() { return children; }
        public void setChildren(List<PageNode> children) {
            this.children = children != null ? children : new ArrayList<>();
        }
    }
}
