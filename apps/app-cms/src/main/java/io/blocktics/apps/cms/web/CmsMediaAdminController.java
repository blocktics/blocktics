package io.blocktics.apps.cms.web;

import io.blocktics.apps.cms.domain.CmsMedia;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.apps.cms.service.CmsMediaService;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.SiteSummary;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Biblioteca de Documentos y Multimedia (ADR-0035 / ADR-0056):
 * - Vista por sitio: {@code /admin/cms/media} (Gestión del Sitio)
 * - Vista global de instancia: {@code /admin/cms/media/global} (Panel de Control)
 * - API JSON para el selector ({@code /cms/bt-media-picker.js}) y gestión desde la UI.
 */
@Controller
@RequestMapping("/admin/cms/media")
@PreAuthorize("@access.can('cms:media:manage')")
public class CmsMediaAdminController {

    private static final Logger log = LoggerFactory.getLogger(CmsMediaAdminController.class);

    private final CmsMediaService mediaService;
    private final SiteRepository siteRepository;
    private final PlatformAPI platformAPI;

    public CmsMediaAdminController(CmsMediaService mediaService, SiteRepository siteRepository, PlatformAPI platformAPI) {
        this.mediaService = mediaService;
        this.siteRepository = siteRepository;
        this.platformAPI = platformAPI;
    }

    @GetMapping
    public String list(@RequestParam(required = false) String type,
                       @RequestParam(required = false) String q,
                       HttpSession session,
                       Model model) {
        UUID instanceId = instanceId();
        Site site = activeSite(session, instanceId);
        CmsMedia.MediaType mediaType = parseMediaType(type);
        List<CmsMedia> items = filterByQuery(mediaService.list(instanceId, site != null ? site.getId() : null, mediaType), q);

        model.addAttribute("controlPanelMode", false);
        model.addAttribute("activeSite", site);
        model.addAttribute("sites", List.of());
        model.addAttribute("siteNames", siteNameMap(instanceId));
        model.addAttribute("selectedType", mediaType != null ? mediaType.name() : "ALL");
        model.addAttribute("selectedSiteFilter", "active");
        model.addAttribute("searchQuery", q != null ? q : "");
        model.addAttribute("mediaItems", items);
        model.addAttribute("storageKind", mediaService.storageKind());
        model.addAttribute("pageTitle", "Documentos y Multimedia");
        return "cms/media/list";
    }

    /** Vista a nivel de Panel de Control: lista todos los archivos de todos los sitios de la instancia. */
    @GetMapping("/global")
    public String listControlPanel(@RequestParam(required = false) String type,
                                   @RequestParam(required = false) String siteFilter,
                                   @RequestParam(required = false) String q,
                                   Model model) {
        UUID instanceId = instanceId();
        CmsMedia.MediaType mediaType = parseMediaType(type);
        List<Site> sites = siteRepository.findByInstanceId(instanceId).stream()
                .sorted((a, b) -> String.CASE_INSENSITIVE_ORDER.compare(a.getName(), b.getName()))
                .toList();

        boolean sharedOnly = "shared".equalsIgnoreCase(siteFilter);
        UUID filterSiteId = null;
        if (siteFilter != null && !siteFilter.isBlank() && !"all".equalsIgnoreCase(siteFilter) && !sharedOnly) {
            try {
                filterSiteId = UUID.fromString(siteFilter.trim());
            } catch (IllegalArgumentException ignored) {
            }
        }

        List<CmsMedia> items = filterByQuery(
                mediaService.listForControlPanel(instanceId, filterSiteId, sharedOnly, mediaType), q);

        model.addAttribute("controlPanelMode", true);
        model.addAttribute("activeSite", null);
        model.addAttribute("sites", sites);
        model.addAttribute("siteNames", siteNameMap(sites));
        model.addAttribute("selectedType", mediaType != null ? mediaType.name() : "ALL");
        model.addAttribute("selectedSiteFilter", sharedOnly ? "shared" : (filterSiteId != null ? filterSiteId.toString() : "all"));
        model.addAttribute("searchQuery", q != null ? q : "");
        model.addAttribute("mediaItems", items);
        model.addAttribute("storageKind", mediaService.storageKind());
        model.addAttribute("pageTitle", "Documentos y Multimedia (Panel de Control)");
        return "cms/media/list";
    }

    @GetMapping(value = "/api", produces = "application/json")
    @ResponseBody
    public List<Map<String, Object>> api(@RequestParam(required = false) String type,
                                         @RequestParam(defaultValue = "false") boolean allSites,
                                         HttpSession session) {
        UUID instanceId = instanceId();
        CmsMedia.MediaType mediaType = parseMediaType(type);
        Site site = allSites ? null : activeSite(session, instanceId);
        Map<UUID, String> siteNames = siteNameMap(instanceId);
        return mediaService.list(instanceId, site != null ? site.getId() : null, mediaType).stream()
                .map(m -> toJson(m, siteNames))
                .toList();
    }

    @PostMapping(value = "/upload", produces = "application/json")
    @ResponseBody
    public ResponseEntity<?> upload(@RequestParam("files") List<MultipartFile> files,
                                    @RequestParam(defaultValue = "false") boolean shared,
                                    @RequestParam(required = false) String siteId,
                                    @RequestParam(required = false) String visibility,
                                    @RequestParam(required = false) String requiredPermission,
                                    HttpSession session) {
        UUID instanceId = instanceId();
        UUID targetSiteId = resolveUploadSiteId(instanceId, shared, siteId, session);
        CmsMedia.Visibility resolvedVisibility = parseVisibility(visibility);
        Map<UUID, String> siteNames = siteNameMap(instanceId);
        List<Map<String, Object>> uploaded = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        for (MultipartFile f : files) {
            try {
                if (f.getSize() > CmsMediaService.MAX_VIDEO_BYTES) {
                    throw new IllegalArgumentException("supera 100 MB");
                }
                CmsMedia m = mediaService.upload(instanceId, targetSiteId, f.getOriginalFilename(), f.getBytes(),
                        resolvedVisibility, requiredPermission);
                uploaded.add(toJson(m, siteNames));
            } catch (IllegalArgumentException e) {
                errors.add(f.getOriginalFilename() + ": " + e.getMessage());
            } catch (Exception e) {
                log.warn("No se pudo subir {}", f.getOriginalFilename(), e);
                errors.add(f.getOriginalFilename() + ": error al guardar");
            }
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", errors.isEmpty());
        body.put("items", uploaded);
        body.put("errors", errors);
        return uploaded.isEmpty() && !errors.isEmpty() ? ResponseEntity.badRequest().body(body) : ResponseEntity.ok(body);
    }

    @PostMapping(value = "/{id}/alt", produces = "application/json")
    @ResponseBody
    public ResponseEntity<?> updateAlt(@PathVariable UUID id, @RequestBody Map<String, String> payload) {
        try {
            UUID instanceId = instanceId();
            return ResponseEntity.ok(toJson(mediaService.updateAlt(instanceId, id, payload.get("alt")), siteNameMap(instanceId)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @PostMapping(value = "/{id}/visibility", produces = "application/json")
    @ResponseBody
    public ResponseEntity<?> updateVisibility(@PathVariable UUID id, @RequestBody Map<String, String> payload) {
        try {
            UUID instanceId = instanceId();
            CmsMedia.Visibility v = parseVisibility(payload.get("visibility"));
            String perm = payload.get("requiredPermission");
            return ResponseEntity.ok(toJson(mediaService.updateVisibility(instanceId, id, v, perm), siteNameMap(instanceId)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping(value = "/{id}/usage", produces = "application/json")
    @ResponseBody
    public Map<String, Object> usage(@PathVariable UUID id, HttpSession session) {
        UUID instanceId = instanceId();
        String url = mediaService.list(instanceId, null).stream()
            .filter(m -> m.getId().equals(id)).map(CmsMedia::getUrl).findFirst().orElse(null);
        return Map.of("count", url == null ? 0 : mediaService.usageCount(instanceId, url));
    }

    @PostMapping(value = "/{id}/delete", produces = "application/json")
    @ResponseBody
    public ResponseEntity<?> delete(@PathVariable UUID id) {
        try {
            mediaService.delete(instanceId(), id);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (Exception e) {
            log.warn("No se pudo borrar el medio {}", id, e);
            return ResponseEntity.internalServerError().body(Map.of("success", false, "error", "No se pudo borrar"));
        }
    }

    private UUID resolveUploadSiteId(UUID instanceId, boolean shared, String siteIdParam, HttpSession session) {
        if (shared || "shared".equalsIgnoreCase(siteIdParam)) {
            return null;
        }
        if (siteIdParam != null && !siteIdParam.isBlank() && !"all".equalsIgnoreCase(siteIdParam)) {
            try {
                UUID parsed = UUID.fromString(siteIdParam.trim());
                return siteRepository.findByIdAndInstanceId(parsed, instanceId).map(Site::getId).orElse(null);
            } catch (IllegalArgumentException ignored) {
            }
        }
        Site site = activeSite(session, instanceId);
        return site != null ? site.getId() : null;
    }

    private CmsMedia.Visibility parseVisibility(String raw) {
        if (raw == null || raw.isBlank()) return CmsMedia.Visibility.PUBLIC;
        try {
            return CmsMedia.Visibility.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return CmsMedia.Visibility.PUBLIC;
        }
    }

    private CmsMedia.MediaType parseMediaType(String raw) {
        if (raw == null || raw.isBlank() || "ALL".equalsIgnoreCase(raw)) return null;
        try {
            return CmsMedia.MediaType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private List<CmsMedia> filterByQuery(List<CmsMedia> items, String q) {
        if (q == null || q.isBlank()) return items;
        String needle = q.trim().toLowerCase(Locale.ROOT);
        return items.stream()
                .filter(m -> (m.getFileName() != null && m.getFileName().toLowerCase(Locale.ROOT).contains(needle))
                        || (m.getAltText() != null && m.getAltText().toLowerCase(Locale.ROOT).contains(needle))
                        || (m.getMimeType() != null && m.getMimeType().toLowerCase(Locale.ROOT).contains(needle)))
                .toList();
    }

    private Map<UUID, String> siteNameMap(UUID instanceId) {
        return siteNameMap(siteRepository.findByInstanceId(instanceId));
    }

    private Map<UUID, String> siteNameMap(List<Site> sites) {
        Map<UUID, String> map = new LinkedHashMap<>();
        if (sites != null) {
            for (Site s : sites) {
                map.put(s.getId(), s.getName());
            }
        }
        return map;
    }

    private Map<String, Object> toJson(CmsMedia m, Map<UUID, String> siteNames) {
        Map<String, Object> j = new LinkedHashMap<>();
        j.put("id", m.getId());
        j.put("url", m.getUrl());
        j.put("fileName", m.getFileName());
        j.put("alt", m.getAltText() != null ? m.getAltText() : "");
        j.put("mediaType", m.getMediaType().name());
        j.put("mimeType", m.getMimeType());
        j.put("width", m.getWidth());
        j.put("height", m.getHeight());
        j.put("sizeBytes", m.getSizeBytes());
        j.put("siteId", m.getSiteId());
        j.put("siteName", m.getSiteId() != null ? siteNames.getOrDefault(m.getSiteId(), "Sitio") : "Compartido");
        j.put("shared", m.getSiteId() == null);
        j.put("visibility", m.getVisibility().name());
        j.put("requiredPermission", m.getRequiredPermission() != null ? m.getRequiredPermission() : "");
        return j;
    }

    private UUID instanceId() {
        return platformAPI.currentTenant().instanceId();
    }

    /** Sitio activo del selector del shell; null en ámbito Global (los medios quedan compartidos). */
    private Site activeSite(HttpSession session, UUID instanceId) {
        Object raw = session != null ? session.getAttribute("cms_active_site_id") : null;
        if (raw instanceof UUID id && !SiteSummary.GLOBAL_SCOPE_ID.equals(id)) {
            return siteRepository.findByIdAndInstanceId(id, instanceId).orElse(null);
        }
        if (raw == null) {
            return siteRepository.findByInstanceId(instanceId).stream()
                .min((a, b) -> String.CASE_INSENSITIVE_ORDER.compare(a.getName(), b.getName())).orElse(null);
        }
        return null;
    }
}
