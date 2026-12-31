package io.blocktics.apps.cms.widget;

import io.blocktics.apps.cms.domain.CmsNavigationMenu;
import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.service.CmsNavigationMenuService;
import io.blocktics.apps.cms.service.CmsNavigationMenuService.MenuItemSpec;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * Construye árboles de navegación jerárquicos y deterministas (ordenados por {@code orderIndex ASC, title ASC})
 * a partir de:
 *   - El árbol de páginas del sitio ({@code source = "pages"}) con modos de raíz configurables:
 *       {@code root}, {@code current-root}, {@code current-children}, {@code current-siblings}, {@code page-slug}
 *   - Un menú personalizado ({@code source = "custom-menu"} + {@code menuCode})
 */
@Service
public class NavigationTreeService {

    public static final Comparator<Page> PAGE_NAV_COMPARATOR = Comparator
            .comparing((Page p) -> p.getOrderIndex() != null ? p.getOrderIndex() : Integer.MAX_VALUE)
            .thenComparing(p -> p.getTitle() != null ? p.getTitle().toLowerCase() : "");

    private final CmsNavigationMenuService customMenuService;

    public NavigationTreeService(CmsNavigationMenuService customMenuService) {
        this.customMenuService = customMenuService;
    }

    /**
     * Ordena una lista plana de páginas por {@code orderIndex ASC, title ASC}.
     */
    public List<Page> sortPages(List<Page> pages) {
        if (pages == null || pages.isEmpty()) return List.of();
        return pages.stream().sorted(PAGE_NAV_COMPARATOR).toList();
    }

    /**
     * Construye el árbol de nodos listo para el motor ADT ({@code List<Map<String, Object>>}).
     * Cada nodo expone: {@code title, slug, url, active, activeBranch, hasChildren, children, target}.
     */
    public List<Map<String, Object>> buildNavNodes(Site site,
                                                   Page currentPage,
                                                   List<Page> sitePages,
                                                   String pageBasePath,
                                                   Map<String, Object> config) {
        String source = str(config.get("source"), "pages").toLowerCase();
        int maxDepth = clampDepth(config.get("maxDepth"), 2);
        String base = pageBasePath != null ? pageBasePath : "";
        String currentSlug = currentPage != null ? currentPage.getSlug() : null;

        if ("custom-menu".equals(source)) {
            String menuCode = str(config.get("menuCode"), "");
            if (!menuCode.isBlank() && site != null && customMenuService != null) {
                Optional<CmsNavigationMenu> menuOpt = customMenuService.findActiveByCode(
                        site.getInstanceId(), site.getId(), menuCode);
                if (menuOpt.isPresent()) {
                    List<MenuItemSpec> items = customMenuService.parseItems(menuOpt.get().getItemsJson());
                    if (base.startsWith("/private/")) {
                        // ADR-0057 §7: en el área privada, sitePages ya viene sin las páginas a las que no tiene
                        // acceso; los enlaces a esas páginas se quitan también del menú personalizado.
                        Set<String> visible = new HashSet<>();
                        for (Page p : sitePages != null ? sitePages : List.<Page>of()) {
                            if (p.getSlug() != null) visible.add(p.getSlug().toLowerCase());
                        }
                        items = onlyVisible(items, visible);
                    }
                    return buildFromCustomItems(items, base, currentSlug, 1, maxDepth);
                }
            }
            return List.of();
        }

        // Modo árbol de páginas del sitio
        List<Page> sorted = sortPages(sitePages);
        if (sorted.isEmpty()) return List.of();

        Map<UUID, Page> byId = new LinkedHashMap<>();
        Map<String, Page> bySlug = new HashMap<>();
        Map<UUID, List<Page>> childrenByParent = new HashMap<>();
        List<Page> rootPages = new ArrayList<>();

        for (Page p : sorted) {
            if (p.getId() != null) byId.put(p.getId(), p);
            if (p.getSlug() != null) bySlug.put(p.getSlug().toLowerCase(), p);
        }
        for (Page p : sorted) {
            UUID parentId = (p.getParentPage() != null) ? p.getParentPage().getId() : null;
            if (parentId != null && byId.containsKey(parentId)) {
                childrenByParent.computeIfAbsent(parentId, k -> new ArrayList<>()).add(p);
            } else {
                rootPages.add(p);
            }
        }

        String rootMode = str(config.get("rootMode"), "root").toLowerCase();
        String rootPageSlug = str(config.get("rootPageSlug"), "").toLowerCase();
        List<Page> startingPages = resolveStartingPages(rootMode, rootPageSlug, currentPage, rootPages, byId, bySlug, childrenByParent);

        Set<UUID> visited = new HashSet<>();
        return buildFromPages(startingPages, childrenByParent, base, currentSlug, 1, maxDepth, visited);
    }

    /** Sustituye los títulos de los nodos (y sus hijos) por los traducidos, según el slug de la página. */
    @SuppressWarnings("unchecked")
    public static void localizeTitles(List<Map<String, Object>> nodes, Map<String, String> titlesBySlug) {
        if (nodes == null || titlesBySlug == null || titlesBySlug.isEmpty()) return;
        for (Map<String, Object> node : nodes) {
            Object slug = node.get("slug");
            if (slug != null && titlesBySlug.containsKey(slug.toString())) {
                node.put("title", titlesBySlug.get(slug.toString()));
            }
            if (node.get("children") instanceof List<?> children) {
                localizeTitles((List<Map<String, Object>>) children, titlesBySlug);
            }
        }
    }

    private List<Page> resolveStartingPages(String rootMode,
                                            String rootPageSlug,
                                            Page currentPage,
                                            List<Page> rootPages,
                                            Map<UUID, Page> byId,
                                            Map<String, Page> bySlug,
                                            Map<UUID, List<Page>> childrenByParent) {
        return switch (rootMode) {
            case "current-root" -> {
                Page topAncestor = findTopLevelAncestor(currentPage, byId);
                if (topAncestor == null || topAncestor.getId() == null) yield rootPages;
                yield childrenByParent.getOrDefault(topAncestor.getId(), List.of());
            }
            case "current-children" -> {
                if (currentPage == null || currentPage.getId() == null) yield List.of();
                yield childrenByParent.getOrDefault(currentPage.getId(), List.of());
            }
            case "current-siblings" -> {
                if (currentPage == null) yield rootPages;
                UUID parentId = (currentPage.getParentPage() != null) ? currentPage.getParentPage().getId() : null;
                if (parentId == null || !byId.containsKey(parentId)) yield rootPages;
                yield childrenByParent.getOrDefault(parentId, List.of());
            }
            case "page-slug" -> {
                if (rootPageSlug.isBlank()) yield rootPages;
                Page anchor = bySlug.get(rootPageSlug);
                if (anchor == null || anchor.getId() == null) yield List.of();
                yield childrenByParent.getOrDefault(anchor.getId(), List.of());
            }
            default -> rootPages; // "root"
        };
    }

    private Page findTopLevelAncestor(Page page, Map<UUID, Page> byId) {
        if (page == null) return null;
        Page cursor = (page.getId() != null && byId.containsKey(page.getId())) ? byId.get(page.getId()) : page;
        Set<UUID> seen = new HashSet<>();
        while (cursor.getParentPage() != null && cursor.getParentPage().getId() != null) {
            UUID pid = cursor.getParentPage().getId();
            if (!seen.add(pid) || !byId.containsKey(pid)) break;
            cursor = byId.get(pid);
        }
        return cursor;
    }

    private List<Map<String, Object>> buildFromPages(List<Page> levelPages,
                                                     Map<UUID, List<Page>> childrenByParent,
                                                     String basePath,
                                                     String currentSlug,
                                                     int depth,
                                                     int maxDepth,
                                                     Set<UUID> visited) {
        List<Map<String, Object>> nodes = new ArrayList<>();
        for (Page p : levelPages) {
            // config.navPlacement = footer | none: la página no aparece en menús de navegación por páginas
            if (!p.showInHeader()) continue;
            if (p.getId() != null && !visited.add(p.getId())) continue;

            List<Map<String, Object>> children = List.of();
            if (depth < maxDepth && p.getId() != null) {
                List<Page> childPages = childrenByParent.getOrDefault(p.getId(), List.of());
                if (!childPages.isEmpty()) {
                    children = buildFromPages(childPages, childrenByParent, basePath, currentSlug, depth + 1, maxDepth, visited);
                }
            }

            boolean active = currentSlug != null && currentSlug.equals(p.getSlug());
            boolean activeBranch = active || children.stream().anyMatch(c -> Boolean.TRUE.equals(c.get("activeBranch")));

            Map<String, Object> node = new LinkedHashMap<>();
            node.put("title", p.getTitle() != null ? p.getTitle() : p.getSlug());
            node.put("slug", p.getSlug() != null ? p.getSlug() : "");
            node.put("url", basePath + "/" + (p.getSlug() != null ? p.getSlug() : ""));
            node.put("active", active);
            node.put("activeBranch", activeBranch);
            node.put("hasChildren", !children.isEmpty());
            node.put("children", children);
            node.put("isPublic", !Boolean.FALSE.equals(p.getIsPublic()));
            node.put("target", "_self");
            nodes.add(node);
        }
        return nodes;
    }

    /** Quita los elementos que enlazan a una página del sitio que no está entre las visibles. */
    static List<MenuItemSpec> onlyVisible(List<MenuItemSpec> items, Set<String> visibleSlugs) {
        if (items == null) return List.of();
        List<MenuItemSpec> out = new ArrayList<>();
        for (MenuItemSpec item : items) {
            if (item == null) continue;
            if (item.pageSlug() != null && !item.pageSlug().isBlank()
                    && !visibleSlugs.contains(item.pageSlug().trim().toLowerCase())) {
                continue;
            }
            List<MenuItemSpec> children = item.children() != null ? onlyVisible(item.children(), visibleSlugs) : null;
            out.add(new MenuItemSpec(item.label(), item.url(), item.pageSlug(), item.openInNewTab(), children));
        }
        return out;
    }

    private List<Map<String, Object>> buildFromCustomItems(List<MenuItemSpec> items,
                                                           String basePath,
                                                           String currentSlug,
                                                           int depth,
                                                           int maxDepth) {
        if (items == null || items.isEmpty()) return List.of();
        List<Map<String, Object>> nodes = new ArrayList<>();
        for (MenuItemSpec item : items) {
            if (item == null || item.label() == null || item.label().isBlank()) continue;

            List<Map<String, Object>> children = List.of();
            if (depth < maxDepth && item.children() != null && !item.children().isEmpty()) {
                children = buildFromCustomItems(item.children(), basePath, currentSlug, depth + 1, maxDepth);
            }

            String resolvedUrl;
            boolean active = false;
            if (item.pageSlug() != null && !item.pageSlug().isBlank()) {
                String slug = item.pageSlug().trim();
                resolvedUrl = basePath + "/" + slug;
                active = currentSlug != null && currentSlug.equalsIgnoreCase(slug);
            } else {
                resolvedUrl = item.url() != null ? item.url().trim() : "#";
            }
            boolean activeBranch = active || children.stream().anyMatch(c -> Boolean.TRUE.equals(c.get("activeBranch")));

            Map<String, Object> node = new LinkedHashMap<>();
            node.put("title", item.label().trim());
            node.put("slug", item.pageSlug() != null ? item.pageSlug().trim() : "");
            node.put("url", resolvedUrl);
            node.put("active", active);
            node.put("activeBranch", activeBranch);
            node.put("hasChildren", !children.isEmpty());
            node.put("children", children);
            node.put("target", Boolean.TRUE.equals(item.openInNewTab()) ? "_blank" : "_self");
            nodes.add(node);
        }
        return nodes;
    }

    private String str(Object val, String fallback) {
        if (val == null) return fallback;
        String s = val.toString().trim();
        return s.isEmpty() ? fallback : s;
    }

    private int clampDepth(Object raw, int defaultVal) {
        if (raw == null) return defaultVal;
        try {
            return Math.max(1, Math.min(3, Integer.parseInt(raw.toString().trim())));
        } catch (NumberFormatException e) {
            return defaultVal;
        }
    }
}
