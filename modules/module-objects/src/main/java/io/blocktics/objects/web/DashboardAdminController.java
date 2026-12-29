package io.blocktics.objects.web;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.objects.dashboard.DashboardBlock;
import io.blocktics.objects.dashboard.DashboardDates;
import io.blocktics.objects.dashboard.DashboardService;
import io.blocktics.objects.domain.Dashboard;
import io.blocktics.platform.api.DashboardDataProvider;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.SiteContextProvider;
import io.blocktics.platform.api.SiteSummary;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import io.blocktics.platform.security.AccessService;
import io.blocktics.platform.security.PermissionNames;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/** Tableros configurables del panel (capa 3): ver, crear y editar tableros y sus bloques. */
@Controller
@RequestMapping("/admin/dashboards")
// ADR-0057: crear y configurar tableros pide dashboards:boards:manage; verlos, dashboards:{código}:view.
@PreAuthorize("@access.can('dashboards:boards:manage')")
public class DashboardAdminController {

    private final DashboardService service;
    private final ObjectProvider<SiteContextProvider> siteContextProvider;
    private final PlatformAPI platformAPI;
    private final ObjectMapper objectMapper;
    private final ZoneId zone;

    public DashboardAdminController(DashboardService service,
                                    ObjectProvider<SiteContextProvider> siteContextProvider,
                                    PlatformAPI platformAPI,
                                    ObjectProvider<ObjectMapper> objectMapper,
                                    @Value("${blocktics.objects.admin-timezone:America/Bogota}") String zoneId) {
        this.service = service;
        this.siteContextProvider = siteContextProvider;
        this.platformAPI = platformAPI;
        this.objectMapper = objectMapper.getIfAvailable(ObjectMapper::new);
        ZoneId z;
        try {
            z = ZoneId.of(zoneId);
        } catch (Exception e) {
            z = ZoneId.of("America/Bogota");
        }
        this.zone = z;
    }

    private AccessService access;

    @Autowired(required = false)
    void setAccess(AccessService access) {
        this.access = access;
    }

    // ── Sitios (mismo criterio que el selector de sitio del panel) ─────────

    private List<SiteSummary> sites() {
        SiteContextProvider provider = siteContextProvider.getIfAvailable();
        if (provider == null) return List.of();
        try {
            return provider.findSitesForInstance(platformAPI.currentTenant().instanceId()).stream()
                .filter(site -> !site.isGlobal()).toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    private SiteSummary activeSite(HttpSession session, List<SiteSummary> sites) {
        Object raw = session != null ? session.getAttribute(ObjectAdminController.SESSION_ACTIVE_SITE_ID) : null;
        if (SiteSummary.GLOBAL_SCOPE_ID.equals(raw)) return null;
        if (raw instanceof UUID id) {
            for (SiteSummary s : sites) if (s.id().equals(id)) return s;
        }
        return sites.isEmpty() ? null : sites.get(0);
    }

    // ── Tableros ───────────────────────────────────────────────────────────

    @GetMapping
    public String list(Model model) {
        model.addAttribute("dashboards", service.findAll());
        model.addAttribute("pageTitle", "Tableros");
        return "dashboards/list";
    }

    @GetMapping("/new")
    public String newForm(Model model) {
        Dashboard d = new Dashboard();
        model.addAttribute("dashboard", d);
        model.addAttribute("isNew", true);
        model.addAttribute("pageTitle", "Nuevo tablero");
        return "dashboards/form";
    }

    @PostMapping
    public String create(@RequestParam String name, @RequestParam(required = false) String description,
                         @RequestParam(defaultValue = "site") String scope, @RequestParam(required = false) String menu,
                         @RequestParam(defaultValue = "0") int position, RedirectAttributes redirect) {
        try {
            Dashboard d = service.save(null, name, description, scope, "true".equals(menu), position);
            redirect.addFlashAttribute("successMessage", "Tablero creado. Agrega su primer bloque.");
            return "redirect:/admin/dashboards/" + d.getId() + "/blocks/new";
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/dashboards/new";
        }
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public String view(@PathVariable UUID id, HttpSession session, Model model, RedirectAttributes redirect) {
        Optional<Dashboard> opt = service.find(id);
        if (opt.isEmpty()) {
            redirect.addFlashAttribute("errorMessage", "Tablero no encontrado.");
            return "redirect:/admin/dashboards";
        }
        Dashboard d = opt.get();
        List<SiteSummary> sites = sites();
        SiteSummary active = d.isGlobal() ? null : activeSite(session, sites);
        String permission = PermissionNames.dashboardView(d.getCode());
        if (access == null || !access.can(permission, active != null ? active.id() : null)) {
            // Tablero por sitio: el primer sitio donde sí puede verlo. Tablero global: solo con rol global.
            Set<UUID> allowed = access != null && !d.isGlobal() ? access.sitesWhere(permission) : Set.of();
            active = sites.stream().filter(s -> allowed.contains(s.id())).findFirst().orElse(null);
            if (active == null) throw new AccessDeniedException("No tienes permiso para ver este tablero.");
        }
        Map<String, String> siteNames = new HashMap<>();
        sites.forEach(s -> siteNames.put(s.id().toString(), s.name()));
        model.addAttribute("dashboard", d);
        model.addAttribute("siteName", active != null ? active.name() : null);
        model.addAttribute("canManage", access != null && access.can(PermissionNames.DASHBOARDS_MANAGE));
        model.addAttribute("blocks", service.render(d, active != null ? active.id() : null, siteNames, LocalDate.now(zone), zone.getId()));
        model.addAttribute("pageTitle", d.getName());
        return "dashboards/view";
    }

    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable UUID id, Model model, RedirectAttributes redirect) {
        Optional<Dashboard> opt = service.find(id);
        if (opt.isEmpty()) return "redirect:/admin/dashboards";
        model.addAttribute("dashboard", opt.get());
        model.addAttribute("isNew", false);
        model.addAttribute("pageTitle", "Editar tablero");
        return "dashboards/form";
    }

    @PostMapping("/{id}")
    public String update(@PathVariable UUID id, @RequestParam String name, @RequestParam(required = false) String description,
                         @RequestParam(defaultValue = "site") String scope, @RequestParam(required = false) String menu,
                         @RequestParam(defaultValue = "0") int position, RedirectAttributes redirect) {
        try {
            service.save(id, name, description, scope, "true".equals(menu), position);
            redirect.addFlashAttribute("successMessage", "Tablero guardado.");
            return "redirect:/admin/dashboards/" + id;
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/dashboards/" + id + "/edit";
        }
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirect) {
        service.delete(id);
        redirect.addFlashAttribute("successMessage", "Tablero eliminado.");
        return "redirect:/admin/dashboards";
    }

    // ── Bloques ────────────────────────────────────────────────────────────

    @GetMapping("/{id}/blocks/new")
    public String newBlock(@PathVariable UUID id, Model model) {
        return blockForm(id, -1, model);
    }

    @GetMapping("/{id}/blocks/{index}/edit")
    public String editBlock(@PathVariable UUID id, @PathVariable int index, Model model) {
        return blockForm(id, index, model);
    }

    private String blockForm(UUID id, int index, Model model) {
        Optional<Dashboard> opt = service.find(id);
        if (opt.isEmpty()) return "redirect:/admin/dashboards";
        Dashboard d = opt.get();
        Map<String, Object> raw = index >= 0 && index < d.getBlocks().size() ? d.getBlocks().get(index) : Map.of("width", 1);
        DashboardBlock block = DashboardBlock.of(raw);
        List<Map<String, Object>> sources = new ArrayList<>();
        service.sources().forEach((key, s) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", key);
            m.put("name", s.name() + ("workflow".equals(key.substring(0, key.indexOf(':'))) ? " (flujo)" : ""));
            m.put("siteScoped", s.siteScoped());
            m.put("fields", s.fields());
            sources.add(m);
        });
        Map<String, Object> state = new LinkedHashMap<>(block.toMap());
        List<Map<String, String>> filters = new ArrayList<>();
        for (DashboardDataProvider.Filter f : block.filters()) filters.add(Map.of("field", f.field(), "value", f.value()));
        while (filters.size() < 2) filters.add(Map.of("field", "", "value", ""));
        state.put("filters", filters);
        state.putIfAbsent("field", "");
        state.putIfAbsent("groupBy", "");
        state.putIfAbsent("dateField", "");
        state.putIfAbsent("range", "");
        state.put("money", block.money());
        state.put("compare", block.compare());
        List<Map<String, String>> presets = new ArrayList<>();
        for (String p : DashboardDates.PRESETS) presets.add(Map.of("code", p, "label", DashboardDates.label(p)));
        model.addAttribute("dashboard", d);
        model.addAttribute("index", index);
        model.addAttribute("formJson", json(Map.of("sources", sources, "block", state, "presets", presets)));
        model.addAttribute("pageTitle", index >= 0 ? "Editar bloque" : "Nuevo bloque");
        return "dashboards/block-form";
    }

    @PostMapping("/{id}/blocks")
    public String saveBlock(@PathVariable UUID id, @RequestParam Map<String, String> p,
                            @RequestParam(defaultValue = "-1") int index, RedirectAttributes redirect) {
        Map<String, Object> raw = new LinkedHashMap<>();
        for (String k : List.of("title", "source", "metric", "field", "groupBy", "dateField", "range", "display", "limit", "width")) {
            if (p.get(k) != null) raw.put(k, p.get(k));
        }
        raw.put("money", "true".equals(p.get("money")));
        raw.put("compare", "true".equals(p.get("compare")));
        List<Map<String, Object>> filters = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            String f = p.get("filterField" + i);
            String v = p.get("filterValue" + i);
            if (f != null && !f.isBlank() && v != null && !v.isBlank()) filters.add(Map.of("field", f, "value", v));
        }
        raw.put("filters", filters);
        try {
            service.saveBlock(id, index, raw);
            redirect.addFlashAttribute("successMessage", "Bloque guardado.");
            return "redirect:/admin/dashboards/" + id;
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/dashboards/" + id + (index >= 0 ? "/blocks/" + index + "/edit" : "/blocks/new");
        }
    }

    @PostMapping("/{id}/blocks/{index}/delete")
    public String deleteBlock(@PathVariable UUID id, @PathVariable int index, RedirectAttributes redirect) {
        service.deleteBlock(id, index);
        redirect.addFlashAttribute("successMessage", "Bloque eliminado.");
        return "redirect:/admin/dashboards/" + id;
    }

    @PostMapping("/{id}/blocks/{index}/move")
    public String moveBlock(@PathVariable UUID id, @PathVariable int index, @RequestParam int delta) {
        service.moveBlock(id, index, delta < 0 ? -1 : 1);
        return "redirect:/admin/dashboards/" + id;
    }

    /** JSON para incrustar en la página; «</» se escapa para que no cierre el script. */
    private String json(Object o) {
        try {
            return objectMapper.writeValueAsString(o).replace("</", "<\\/");
        } catch (Exception e) {
            return "{}";
        }
    }
}
