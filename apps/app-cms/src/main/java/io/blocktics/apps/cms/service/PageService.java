package io.blocktics.apps.cms.service;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.cms.domain.Content;
import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.dto.PageDto;
import io.blocktics.apps.cms.dto.PageLayoutDto;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.repository.PageRepository;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.platform.api.PlatformAPI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Transactional
public class PageService {

    private static final Logger log = LoggerFactory.getLogger(PageService.class);

    private final PageRepository pageRepository;
    private final SiteRepository siteRepository;
    private final ContentRepository contentRepository;
    private final PlatformAPI platformAPI;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public PageService(PageRepository pageRepository, SiteRepository siteRepository,
                       ContentRepository contentRepository, PlatformAPI platformAPI) {
        this.pageRepository = pageRepository;
        this.siteRepository = siteRepository;
        this.contentRepository = contentRepository;
        this.platformAPI = platformAPI;
    }

    @Transactional(readOnly = true)
    public List<PageDto> findAll() {
        return findByInstance(currentInstanceId());
    }

    @Transactional(readOnly = true)
    public List<PageDto> findByInstance(UUID instanceId) {
        return pageRepository.findByInstanceIdOrderByOrderIndexAscTitleAsc(requireCurrentInstance(instanceId))
            .stream().map(PageDto::from).toList();
    }

    @Transactional(readOnly = true)
    public List<PageDto> findBySite(UUID siteId) {
        if (siteId == null) return List.of();
        UUID instanceId = currentInstanceId();
        return pageRepository.findBySiteIdAndInstanceIdOrderByOrderIndexAscTitleAsc(siteId, instanceId)
            .stream().map(PageDto::from).toList();
    }

    @Transactional(readOnly = true)
    public Optional<PageDto> findById(UUID id) {
        return pageRepository.findByIdAndInstanceId(id, currentInstanceId()).map(PageDto::from);
    }

    @Transactional(readOnly = true)
    public Optional<PageDto> findBySlug(UUID siteId, String slug) {
        return pageRepository.findBySiteIdAndInstanceIdAndSlug(siteId, currentInstanceId(), slug)
            .map(PageDto::from);
    }

    public PageDto create(PageDto dto) {
        if (dto.getSiteId() == null) {
            throw new IllegalArgumentException("siteId es requerido — la página debe pertenecer a un sitio");
        }
        UUID instanceId = currentInstanceId();
        if (!siteRepository.findByIdAndInstanceId(dto.getSiteId(), instanceId).isPresent()) {
            throw new IllegalArgumentException("El sitio no pertenece al tenant actual");
        }

        UUID authorId = null;
        try {
            authorId = platformAPI.currentUser().id();
        } catch (Exception ignored) {
            authorId = dto.getAuthorId();
        }
        if (authorId == null) {
            throw new IllegalArgumentException("authorId es requerido");
        }

        Page page = new Page();
        page.setTitle(dto.getTitle());
        page.setDescription(dto.getDescription());
        page.setInstanceId(instanceId);
        page.setAuthorId(authorId);
        page.setSiteId(dto.getSiteId());
        page.setPageTypeId(dto.getPageTypeId());
        page.setLayoutData(dto.getLayoutData());
        page.setSeoData(dto.getSeoData());
        boolean isPublic = dto.getIsPublic() != null ? dto.getIsPublic() : false;
        page.setIsPublic(isPublic);
        page.setAccessPermission(validAccessPermission(dto.getAccessPermission()));
        if (dto.getNavPlacement() != null) page.setNavPlacement(dto.getNavPlacement());
        if (dto.getStatus() == Page.PageStatus.PUBLISHED) {
            page.publish();
        } else {
            page.setIsPublished(false);
            page.setStatus(dto.getStatus() != null ? dto.getStatus() : Page.PageStatus.DRAFT);
        }
        page.setOrderIndex(dto.getOrderIndex() != null ? dto.getOrderIndex() : 0);

        if (dto.getParentPageId() != null) {
            Page parent = resolveAndValidateParent(dto.getParentPageId(), dto.getSiteId(), instanceId, isPublic, null);
            page.setParentPage(parent);
        }

        if (dto.getSlug() != null && !dto.getSlug().isBlank()) {
            page.setSlug(normalizeSlug(dto.getSlug()));
        } else if (dto.getTitle() != null && !dto.getTitle().isBlank()) {
            page.setSlug(normalizeSlug(dto.getTitle()));
        }

        Page saved = pageRepository.save(page);
        log.info("Página creada: {} ({})", saved.getTitle(), saved.getId());
        return PageDto.from(saved);
    }

    private static final java.util.regex.Pattern PERMISSION_NAME =
        java.util.regex.Pattern.compile("^[a-z0-9_-]+(:[a-z0-9_-]+){1,2}$");

    /** ADR-0057: nombre de permiso válido ({@code módulo:recurso[:acción]}) o {@code null} si viene vacío. */
    static String validAccessPermission(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String name = raw.trim().toLowerCase(java.util.Locale.ROOT);
        if (!PERMISSION_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Permiso no válido: '" + raw.trim() + "'. Usa la forma módulo:recurso:acción, p. ej. objects:pedido:read.");
        }
        return name;
    }

    public Optional<PageDto> update(UUID id, PageDto dto) {
        UUID instanceId = currentInstanceId();
        return pageRepository.findByIdAndInstanceId(id, instanceId).map(page -> {
            page.setTitle(dto.getTitle());
            page.setDescription(dto.getDescription());
            if (dto.getLayoutData() != null) {
                page.setLayoutData(dto.getLayoutData());
            }
            page.setSeoData(dto.getSeoData());
            if (dto.getSiteId() != null) {
                if (!siteRepository.findByIdAndInstanceId(dto.getSiteId(), instanceId).isPresent()) {
                    throw new IllegalArgumentException("El sitio especificado no pertenece al tenant actual");
                }
                page.setSiteId(dto.getSiteId());
            }
            if (dto.getPageTypeId() != null) page.setPageTypeId(dto.getPageTypeId());
            if (dto.getIsPublic() != null) page.setIsPublic(dto.getIsPublic());
            // null = no viene en la petición (se conserva); vacío = quitar el permiso.
            if (dto.getAccessPermission() != null) {
                page.setAccessPermission(validAccessPermission(dto.getAccessPermission()));
            }
            // null = no viene en la petición (se conserva)
            if (dto.getNavPlacement() != null) {
                page.setNavPlacement(dto.getNavPlacement());
            }
            page.setOrderIndex(dto.getOrderIndex() != null ? dto.getOrderIndex() : page.getOrderIndex());

            if (dto.getParentPageId() != null) {
                Page parent = resolveAndValidateParent(
                    dto.getParentPageId(),
                    page.getSiteId(),
                    instanceId,
                    Boolean.TRUE.equals(page.getIsPublic()),
                    page.getId()
                );
                page.setParentPage(parent);
            } else {
                page.setParentPage(null);
            }

            if (dto.getSlug() != null && !dto.getSlug().isBlank()) {
                page.setSlug(normalizeSlug(dto.getSlug()));
            }
            if (dto.getStatus() != null) {
                page.setStatus(dto.getStatus());
                if (dto.getStatus() == Page.PageStatus.PUBLISHED) {
                    page.setIsPublished(true);
                } else {
                    page.setIsPublished(false);
                }
            }
            return PageDto.from(pageRepository.save(page));
        });
    }

    private Page resolveAndValidateParent(UUID parentPageId,
                                          UUID siteId,
                                          UUID instanceId,
                                          boolean isPublic,
                                          UUID currentPageId) {
        if (currentPageId != null && currentPageId.equals(parentPageId)) {
            throw new IllegalArgumentException("Una página no puede ser padre de sí misma");
        }
        Page parent = pageRepository.findByIdAndInstanceId(parentPageId, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("La página padre no existe en la instancia actual"));

        if (siteId != null && !siteId.equals(parent.getSiteId())) {
            throw new IllegalArgumentException("La página padre debe pertenecer al mismo sitio");
        }
        if (Boolean.TRUE.equals(parent.getIsPublic()) != isPublic) {
            throw new IllegalArgumentException("La página padre debe tener la misma visibilidad (pública o privada)");
        }

        // Prevenir ciclos en la jerarquía
        if (currentPageId != null) {
            Page cursor = parent.getParentPage();
            int guard = 0;
            while (cursor != null && guard++ < 50) {
                if (currentPageId.equals(cursor.getId())) {
                    throw new IllegalArgumentException("Jerarquía inválida: se detectó una referencia circular");
                }
                cursor = cursor.getParentPage();
            }
        }
        return parent;
    }

    private String normalizeSlug(String raw) {
        String normalized = java.text.Normalizer.normalize(raw.trim().toLowerCase(), java.text.Normalizer.Form.NFD)
            .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("(^-|-$)", "");
        return normalized.isBlank() ? "pagina" : normalized;
    }

    public Optional<PageDto> updateLayout(UUID id, String layoutJson) {
        if (layoutJson == null || layoutJson.isBlank()) {
            throw new IllegalArgumentException("El contenido del diseño no puede estar vacío");
        }
        if (layoutJson.length() > 500_000) {
            throw new IllegalArgumentException("El tamaño del diseño excede el límite permitido (500 KB)");
        }

        PageLayoutDto layoutDto;
        try {
            layoutDto = objectMapper.readValue(layoutJson, PageLayoutDto.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("Formato JSON de diseño inválido: " + e.getMessage());
        }
        for (PageLayoutDto.LayoutSectionDto section : layoutDto.getSections()) {
            if (section == null) continue;
            try {
                section.validatedWindow();
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Sección «" + section.getName() + "»: " + e.getMessage(), e);
            }
        }

        UUID instanceId = currentInstanceId();
        return pageRepository.findByIdAndInstanceId(id, instanceId).map(page -> {
            Set<UUID> contentIds = layoutDto.collectAllContentIds();
            if (!contentIds.isEmpty()) {
                List<Content> validContents = contentRepository.findBySiteIdAndInstanceIdAndIdInAndArchivedFalse(
                    page.getSiteId(), instanceId, contentIds
                );
                Set<UUID> validIds = validContents.stream().map(Content::getId).collect(Collectors.toSet());
                // También permitir Contenidos Globales (site_id IS NULL) de la misma instancia
                if (validIds.size() < contentIds.size()) {
                    List<Content> globalContents = contentRepository.findByInstanceIdAndSiteIdIsNullAndIdInAndArchivedFalse(
                        instanceId, contentIds
                    );
                    if (globalContents != null) {
                        globalContents.forEach(c -> validIds.add(c.getId()));
                    }
                }
                for (UUID cId : contentIds) {
                    if (!validIds.contains(cId)) {
                        throw new IllegalArgumentException("El contenido " + cId + " no existe o no pertenece al sitio de la página");
                    }
                }
            }

            page.setLayoutData(layoutJson);
            Page saved = pageRepository.save(page);
            log.info("Layout actualizado para la página {} ({})", saved.getTitle(), saved.getId());
            return PageDto.from(saved);
        });
    }

    public Optional<PageDto> publish(UUID id) {
        return pageRepository.findByIdAndInstanceId(id, currentInstanceId()).map(page -> {
            page.publish();
            return PageDto.from(pageRepository.save(page));
        });
    }

    public Optional<PageDto> archive(UUID id) {
        return pageRepository.findByIdAndInstanceId(id, currentInstanceId()).map(page -> {
            page.archive();
            return PageDto.from(pageRepository.save(page));
        });
    }

    public boolean delete(UUID id) {
        UUID instanceId = currentInstanceId();
        if (!pageRepository.existsByIdAndInstanceId(id, instanceId)) return false;
        pageRepository.deleteById(id);
        log.info("Página eliminada: {}", id);
        return true;
    }

    private UUID currentInstanceId() {
        return platformAPI.currentTenant().instanceId();
    }

    private UUID requireCurrentInstance(UUID requestedInstanceId) {
        UUID current = currentInstanceId();
        if (!current.equals(requestedInstanceId)) {
            throw new IllegalArgumentException("El tenant solicitado no coincide con el tenant autenticado");
        }
        return current;
    }

    /** Posición de una página dentro del árbol: padre (null = raíz) y orden entre hermanos. */
    public record TreePosition(UUID id, UUID parentId, int orderIndex) {}

    /**
     * Aplica el orden y la jerarquía elegidos arrastrando en el árbol de páginas (ADR-0056, fase 3).
     * Todas las páginas deben ser del sitio indicado y de la misma visibilidad (pública/privada);
     * el padre debe estar en el mismo sitio y el resultado no puede tener ciclos.
     *
     * @return cuántas páginas cambiaron
     */
    public int reorderTree(UUID siteId, List<TreePosition> positions) {
        if (siteId == null || positions == null || positions.isEmpty()) return 0;
        java.util.Map<UUID, Page> pages = pageRepository.findBySiteId(siteId).stream()
            .collect(Collectors.toMap(Page::getId, p -> p));
        java.util.Map<UUID, UUID> newParent = new java.util.HashMap<>();
        Boolean visibility = null;
        for (TreePosition pos : positions) {
            Page page = pages.get(pos.id());
            if (page == null) throw new IllegalArgumentException("La página " + pos.id() + " no pertenece a este sitio");
            if (pos.parentId() != null && !pages.containsKey(pos.parentId())) {
                throw new IllegalArgumentException("La página padre " + pos.parentId() + " no pertenece a este sitio");
            }
            boolean pub = Boolean.TRUE.equals(page.getIsPublic());
            if (visibility == null) visibility = pub;
            else if (visibility != pub) throw new IllegalArgumentException("No se pueden mezclar páginas públicas y privadas");
            newParent.put(pos.id(), pos.parentId());
        }
        // Detectar ciclos con la jerarquía resultante (las páginas no enviadas conservan su padre)
        for (UUID start : newParent.keySet()) {
            Set<UUID> seen = new java.util.HashSet<>();
            UUID cur = start;
            while (cur != null) {
                if (!seen.add(cur)) throw new IllegalArgumentException("El orden enviado crea un ciclo entre páginas");
                if (newParent.containsKey(cur)) {
                    cur = newParent.get(cur);
                } else {
                    Page p = pages.get(cur);
                    cur = (p != null && p.getParentPage() != null) ? p.getParentPage().getId() : null;
                }
            }
        }
        int changed = 0;
        for (TreePosition pos : positions) {
            Page page = pages.get(pos.id());
            UUID currentParent = page.getParentPage() != null ? page.getParentPage().getId() : null;
            boolean parentChanged = !java.util.Objects.equals(currentParent, pos.parentId());
            boolean orderChanged = !java.util.Objects.equals(page.getOrderIndex(), pos.orderIndex());
            if (!parentChanged && !orderChanged) continue;
            if (parentChanged) {
                Page parent = pos.parentId() != null ? pages.get(pos.parentId()) : null;
                page.setParentPage(parent);
                if (parent != null && Boolean.TRUE.equals(parent.getIsPublic()) != Boolean.TRUE.equals(page.getIsPublic())) {
                    throw new IllegalArgumentException("La página padre debe tener la misma visibilidad");
                }
            }
            page.setOrderIndex(pos.orderIndex());
            pageRepository.save(page);
            changed++;
        }
        log.info("Árbol de páginas reordenado en sitio {}: {} cambios", siteId, changed);
        return changed;
    }
}
