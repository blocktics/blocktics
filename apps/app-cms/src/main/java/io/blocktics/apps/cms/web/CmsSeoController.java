package io.blocktics.apps.cms.web;

import io.blocktics.apps.cms.service.CmsSeoService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

/** {@code /robots.txt} y {@code /sitemap.xml} (RULE-SEO-003 y RULE-SEO-004). */
@RestController
public class CmsSeoController {

    private final CmsSeoService seoService;

    public CmsSeoController(CmsSeoService seoService) {
        this.seoService = seoService;
    }

    @GetMapping(value = "/robots.txt", produces = "text/plain;charset=UTF-8")
    public String robots(HttpServletRequest request) {
        return """
            User-agent: *
            Disallow: /admin
            Disallow: /api/
            Disallow: /login
            Disallow: /private/
            Disallow: /setup

            Sitemap: %s/sitemap.xml
            """.formatted(seoService.baseUrl(request));
    }

    @GetMapping(value = "/sitemap.xml", produces = MediaType.APPLICATION_XML_VALUE + ";charset=UTF-8")
    public String sitemap(HttpServletRequest request) {
        StringBuilder xml = new StringBuilder("""
            <?xml version="1.0" encoding="UTF-8"?>
            <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
            """);
        for (CmsSeoService.SitemapEntry entry : seoService.sitemap(request)) {
            xml.append("  <url><loc>").append(HtmlUtils.htmlEscape(entry.url(), "UTF-8")).append("</loc>");
            if (entry.lastModified() != null) xml.append("<lastmod>").append(entry.lastModified()).append("</lastmod>");
            xml.append("</url>\n");
        }
        return xml.append("</urlset>\n").toString();
    }
}
