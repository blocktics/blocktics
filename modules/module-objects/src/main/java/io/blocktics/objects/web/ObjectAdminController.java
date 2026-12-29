package io.blocktics.objects.web;

import io.blocktics.objects.domain.ObjectDefinition;
import io.blocktics.objects.domain.ObjectRelationship;
import io.blocktics.objects.service.ObjectDefinitionService;
import io.blocktics.objects.service.ObjectEntryService;
import io.blocktics.objects.view.AdminView;
import io.blocktics.platform.api.MicroAppPageScaffolderAPI;
import io.blocktics.platform.api.MicroAppScaffolderAPI;
import io.blocktics.platform.api.ObjectDataAPI;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.SiteContextProvider;
import io.blocktics.platform.api.SiteSummary;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import io.blocktics.objects.security.ObjectAccess;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.net.URI;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Controlador administrativo del Modelador de Objetos Dinámicos (Panel de Control -> Objetos)
 * y CRUD dinámico de registros sobre tablas físicas {@code obj_*}.
 */
@Controller
@RequestMapping("/admin/objects")
// ADR-0057: configurar objetos pide objects:definitions:manage; los registros se miran por objeto y sitio
// (objects:{código}:read|create|update|delete) dentro de cada método.
@PreAuthorize("@access.can('objects:definitions:manage')")
public class ObjectAdminController {

    private final ObjectDefinitionService definitionService;
    private final ObjectEntryService entryService;
    private final MicroAppScaffolderAPI microAppScaffolder;
    private final MicroAppPageScaffolderAPI microAppPageScaffolder;

    public ObjectAdminController(ObjectDefinitionService definitionService,
                                 ObjectEntryService entryService) {
        this(definitionService, entryService, (MicroAppScaffolderAPI) null, (MicroAppPageScaffolderAPI) null);
    }

    @Autowired
    public ObjectAdminController(ObjectDefinitionService definitionService,
                                 ObjectEntryService entryService,
                                 ObjectProvider<MicroAppScaffolderAPI> microAppScaffolderProvider,
                                 ObjectProvider<MicroAppPageScaffolderAPI> microAppPageScaffolderProvider) {
        this(definitionService, entryService,
                microAppScaffolderProvider != null ? microAppScaffolderProvider.getIfAvailable() : null,
                microAppPageScaffolderProvider != null ? microAppPageScaffolderProvider.getIfAvailable() : null);
    }

    public ObjectAdminController(ObjectDefinitionService definitionService,
                                 ObjectEntryService entryService,
                                 MicroAppScaffolderAPI microAppScaffolder,
                                 MicroAppPageScaffolderAPI microAppPageScaffolder) {
        this.definitionService = definitionService;
        this.entryService = entryService;
        this.microAppScaffolder = microAppScaffolder;
        this.microAppPageScaffolder = microAppPageScaffolder;
    }

    /** Atributo de sesión del sitio activo del panel (selector de sitio del shell de administración). */
    static final String SESSION_ACTIVE_SITE_ID = "cms_active_site_id";

    private ObjectProvider<SiteContextProvider> siteContextProvider;
    private PlatformAPI platformAPI;
    /** Zona horaria para «Hoy», «Mañana»… de los filtros rápidos por fecha. */
    private ZoneId zone = ZoneId.of("America/Bogota");

    @Autowired(required = false)
    void setZone(@Value("${blocktics.objects.admin-timezone:America/Bogota}") String zoneId) {
        try {
            this.zone = ZoneId.of(zoneId);
        } catch (Exception ignored) {
            // se queda la zona por defecto
        }
    }

    /** Columna del tablero: un valor del campo «Agrupar por» y sus registros. */
    public record BoardColumn(String value, String label, List<Map<String, Object>> items, long total) {}

    /** Filtro rápido por fecha. */
    public record DatePreset(String code, String label) {}

    private ObjectAccess objectAccess;

    @Autowired(required = false)
    void setObjectAccess(ObjectAccess objectAccess) {
        this.objectAccess = objectAccess;
    }

    /** 403 si no puede (sin verificador de acceso no se permite nada). */
    private void require(ObjectDefinition def, String action, UUID siteId) {
        if (objectAccess == null) throw new AccessDeniedException("Acceso no disponible.");
        objectAccess.require(def, action, siteId);
    }

    private boolean can(ObjectDefinition def, String action, UUID siteId) {
        return objectAccess != null && objectAccess.can(def, action, siteId);
    }

    private ObjectDefinition publishedOrFail(String code) {
        return definitionService.findByCode(code).filter(ObjectDefinition::isPublished)
            .orElseThrow(() -> new IllegalArgumentException("Objeto no encontrado o aún no publicado."));
    }

    /** Sitio del registro (objetos por sitio), para mirar el permiso donde está el registro. */
    private UUID entrySite(ObjectDefinition def, UUID entryId) {
        if (!def.isSiteScoped()) return null;
        return entryService.getEntry(def.getCode(), entryId).map(ObjectAccess::siteOf).orElse(null);
    }

    @Autowired(required = false)
    void setSiteContext(ObjectProvider<SiteContextProvider> siteContextProvider, PlatformAPI platformAPI) {
        this.siteContextProvider = siteContextProvider;
        this.platformAPI = platformAPI;
    }

    /** Sitios de la instancia del usuario; vacío si no hay gestor de sitios. */
    private List<SiteSummary> sites() {
        SiteContextProvider provider = siteContextProvider != null ? siteContextProvider.getIfAvailable() : null;
        if (provider == null || platformAPI == null) {
            return List.of();
        }
        try {
            return provider.findSitesForInstance(platformAPI.currentTenant().instanceId()).stream()
                .filter(site -> !site.isGlobal())
                .toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    /**
     * Sitio activo del panel, resuelto como el selector del shell: el de la sesión, o el primero si no hay
     * ninguno elegido. {@code null} = ámbito global (todos los sitios).
     */
    private SiteSummary activeSite(HttpSession session, List<SiteSummary> sites) {
        Object raw = session != null ? session.getAttribute(SESSION_ACTIVE_SITE_ID) : null;
        if (SiteSummary.GLOBAL_SCOPE_ID.equals(raw)) {
            return null;
        }
        if (raw instanceof UUID id) {
            for (SiteSummary site : sites) {
                if (site.id().equals(id)) return site;
            }
        }
        return sites.isEmpty() ? null : sites.get(0);
    }

    /** Sitio elegido en el formulario del registro, solo si es de la instancia. */
    private Optional<UUID> chosenSite(Map<String, String> params, List<SiteSummary> sites) {
        String raw = params.get("_site_id");
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        return sites.stream().map(SiteSummary::id).filter(id -> id.toString().equals(raw.trim())).findFirst();
    }

    // ── Definiciones de Objetos ─────────────────────────────────────────────

    @GetMapping
    public String list(Model model) {
        List<ObjectDefinition> objects = definitionService.findAll();
        model.addAttribute("objects", objects);
        model.addAttribute("relCounts", definitionService.countRelationships(objects));
        model.addAttribute("pageTitle", "Objetos Dinámicos");
        return "objects/list";
    }

    @GetMapping("/new")
    public String newForm(Model model) {
        ObjectDefinition obj = new ObjectDefinition();
        obj.setStatus(ObjectDefinition.ObjectStatus.DRAFT);
        populateStudioModel(model, obj, "[]", false);
        return "objects/form";
    }

    @PostMapping
    public String create(@ModelAttribute("objectDef") ObjectDefinition form,
                         @RequestParam("fieldsJson") String fieldsJson,
                         RedirectAttributes redirectAttrs) {
        try {
            ObjectDefinition created = definitionService.create(form, fieldsJson);
            redirectAttrs.addFlashAttribute("successMessage",
                "Objeto '" + created.getName() + "' creado en borrador. Haz clic en 'Publicar en BD' para crear su tabla física.");
            return "redirect:/admin/objects/" + created.getId() + "/edit";
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/objects/new";
        }
    }

    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable UUID id, Model model) {
        return definitionService.findById(id).map(obj -> {
            populateStudioModel(model, obj, definitionService.toJson(obj.getFields()), true);
            return "objects/form";
        }).orElse("redirect:/admin/objects");
    }

    @PostMapping("/{id}")
    public String update(@PathVariable UUID id,
                         @ModelAttribute("objectDef") ObjectDefinition form,
                         @RequestParam("fieldsJson") String fieldsJson,
                         RedirectAttributes redirectAttrs) {
        try {
            ObjectDefinition updated = definitionService.update(id, form, fieldsJson);
            redirectAttrs.addFlashAttribute("successMessage",
                updated.isPublished()
                    ? "Objeto actualizado y columnas sincronizadas en la tabla '" + updated.getTableName() + "'."
                    : "Borrador de objeto guardado.");
            return "redirect:/admin/objects/" + id + "/edit";
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/objects/" + id + "/edit";
        }
    }

    @PostMapping("/{id}/publish")
    public String publish(@PathVariable UUID id, RedirectAttributes redirectAttrs) {
        try {
            ObjectDefinition published = definitionService.publish(id);
            redirectAttrs.addFlashAttribute("successMessage",
                "Objeto '" + published.getName() + "' publicado. Tabla física '" + published.getTableName() + "' creada y lista en PostgreSQL.");
            return "redirect:/admin/objects/" + id + "/edit";
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/objects/" + id + "/edit";
        }
    }

    @PostMapping("/{id}/generate-microapp")
    public String generateMicroApp(@PathVariable UUID id, RedirectAttributes redirectAttrs) {
        if (microAppScaffolder == null) {
            redirectAttrs.addFlashAttribute("errorMessage",
                "El módulo de Flujos de Trabajo no está habilitado para generar Micro-Apps.");
            return "redirect:/admin/objects/" + id + "/edit";
        }
        try {
            ObjectDefinition obj = definitionService.findById(id)
                    .orElseThrow(() -> new IllegalArgumentException("Objeto no encontrado."));
            if (!obj.isPublished()) {
                throw new IllegalStateException("Publica el objeto en BD antes de generar su Micro-App.");
            }
            ObjectDataAPI.ObjectSummary summary = new ObjectDataAPI.ObjectSummary(
                    obj.getCode(), obj.getName(), obj.getPluralName(), obj.getTableName(), obj.getFields());

            MicroAppScaffolderAPI.WorkflowScaffoldResult wfResult =
                    microAppScaffolder.scaffoldWorkflowsForObject(summary, obj.getSiteId());

            StringBuilder msg = new StringBuilder("Micro-App lista para '")
                    .append(obj.getName())
                    .append("'. Flujos publicados: /w/")
                    .append(wfResult.createWorkflowSlug())
                    .append(" (crear) y /w/")
                    .append(wfResult.manageWorkflowSlug())
                    .append(" (gestionar).");

            if (microAppPageScaffolder != null) {
                Optional<MicroAppPageScaffolderAPI.PageScaffoldResult> pageOpt =
                        microAppPageScaffolder.scaffoldPageForObject(
                                summary, obj.getSiteId(),
                                wfResult.createWorkflowSlug(), wfResult.manageWorkflowSlug());
                if (pageOpt.isPresent()) {
                    msg.append(" Página CMS lista en ").append(pageOpt.get().publicPath()).append(".");
                }
            }
            redirectAttrs.addFlashAttribute("successMessage", msg.toString());
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", "No se pudo generar la Micro-App: " + e.getMessage());
        }
        return "redirect:/admin/objects/" + id + "/edit";
    }

    @PostMapping("/{id}/relationships")
    public String addRelationship(@PathVariable UUID id,
                                  @RequestParam UUID targetObjectId,
                                  @RequestParam String label,
                                  @RequestParam(required = false) String name,
                                  @RequestParam ObjectRelationship.RelationshipType relationshipType,
                                  RedirectAttributes redirectAttrs) {
        try {
            ObjectRelationship rel = definitionService.addRelationship(id, targetObjectId, label, name, relationshipType);
            redirectAttrs.addFlashAttribute("successMessage",
                Boolean.TRUE.equals(rel.getAppliedToDb())
                    ? "Relación '" + rel.getLabel() + "' creada y aplicada en PostgreSQL."
                    : "Relación '" + rel.getLabel() + "' registrada (se aplicará en BD cuando ambos objetos estén publicados).");
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/objects/" + id + "/edit#relaciones";
    }

    @PostMapping("/{id}/relationships/{relId}/delete")
    public String deleteRelationship(@PathVariable UUID id,
                                     @PathVariable UUID relId,
                                     RedirectAttributes redirectAttrs) {
        try {
            definitionService.deleteRelationship(relId);
            redirectAttrs.addFlashAttribute("successMessage", "Relación eliminada.");
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/objects/" + id + "/edit#relaciones";
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirectAttrs) {
        try {
            definitionService.delete(id);
            redirectAttrs.addFlashAttribute("successMessage", "Objeto eliminado.");
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/objects";
    }

    // ── CRUD Dinámico de Registros (sobre tabla física obj_*) ───────────────

    @GetMapping("/{code}/entries")
    @PreAuthorize("isAuthenticated()")
    public String listEntries(@PathVariable String code,
                              @RequestParam(required = false) String q,
                              @RequestParam(defaultValue = "0") int page,
                              @RequestParam(defaultValue = "20") int size,
                              @RequestParam(required = false) String filtro,
                              @RequestParam(required = false) String fecha,
                              @RequestParam(required = false) String vista,
                              HttpServletRequest request,
                              HttpSession session,
                              Model model,
                              RedirectAttributes redirectAttrs) {
        Optional<ObjectDefinition> defOpt = definitionService.findByCode(code);
        if (defOpt.isEmpty() || !defOpt.get().isPublished()) {
            redirectAttrs.addFlashAttribute("errorMessage", "Objeto no encontrado o aún no publicado.");
            return "redirect:/admin/objects";
        }
        ObjectDefinition def = defOpt.get();
        AdminView view = AdminView.of(def.getAdminView(), def.getFields());
        List<SiteSummary> sites = def.isSiteScoped() ? sites() : List.of();
        SiteSummary active = def.isSiteScoped() ? activeSite(session, sites) : null;
        // ADR-0057 §6: si no puede ver los registros del sitio activo (o de todos), se le muestra el primer
        // sitio donde sí puede; si no hay ninguno, 403.
        if (!can(def, ObjectAccess.READ, active != null ? active.id() : null)) {
            Set<UUID> allowed = objectAccess != null && def.isSiteScoped()
                ? objectAccess.access().sitesWhere(io.blocktics.platform.security.PermissionNames.object(code, ObjectAccess.READ))
                : Set.of();
            active = sites.stream().filter(site -> allowed.contains(site.id())).findFirst().orElse(null);
            if (active == null) throw new AccessDeniedException("No tienes permiso para ver " + def.getPluralName() + ".");
        }
        UUID siteId = active != null ? active.id() : null;
        Map<String, String> siteNames = new HashMap<>();
        sites.forEach(site -> siteNames.put(site.id().toString(), site.name()));

        // Modo: el configurado, salvo que se pida la tabla completa (?vista=tabla).
        String mode = "tabla".equals(vista) ? AdminView.LIST_TABLE
            : view.isBoard() ? AdminView.LIST_BOARD : view.isCards() ? AdminView.LIST_CARDS : AdminView.LIST_TABLE;

        // Filtros rápidos: fecha (sobre el campo de fecha) y valor de «Agrupar por» (fuera del tablero).
        String datePreset = !view.dateField().isEmpty() && fecha != null && AdminView.DATE_PRESETS.contains(fecha) ? fecha : null;
        LocalDate[] range = datePreset != null ? AdminView.dateRange(datePreset, LocalDate.now(zone)) : null;
        List<String> groupOptions = selectOptions(def, view.groupBy());
        String filterValue = filtro != null && groupOptions.contains(filtro) ? filtro : null;

        List<ObjectDataAPI.EntryFilter> filters = new ArrayList<>();
        if (filterValue != null && !AdminView.LIST_BOARD.equals(mode)) {
            filters.add(new ObjectDataAPI.EntryFilter(view.groupBy(), filterValue));
        }
        String sortField = !view.sortField().isEmpty() ? view.sortField() : null;
        boolean sortAsc = sortField != null && view.sortAscending();
        String dateField = range != null ? view.dateField() : null;
        LocalDate from = range != null ? range[0] : null;
        LocalDate to = range != null ? range[1] : null;

        ObjectEntryService.EntryPage entryPage;
        List<BoardColumn> board = List.of();
        if (AdminView.LIST_BOARD.equals(mode)) {
            board = new ArrayList<>();
            long total = 0;
            for (String option : groupOptions) {
                List<ObjectDataAPI.EntryFilter> colFilters = new ArrayList<>(filters);
                colFilters.add(new ObjectDataAPI.EntryFilter(view.groupBy(), option));
                ObjectEntryService.EntryPage col = entryService.searchAdmin(code, siteId,
                    new ObjectDataAPI.EntryQuery(q, colFilters, sortField, sortAsc, 0, 50), dateField, from, to);
                board.add(new BoardColumn(option, view.label(option), col.items(), col.total()));
                total += col.total();
            }
            entryPage = new ObjectEntryService.EntryPage(List.of(), total, 0, 50, 1);
        } else {
            int pageSize = AdminView.LIST_CARDS.equals(mode) ? 24 : size;
            entryPage = entryService.searchAdmin(code, siteId,
                new ObjectDataAPI.EntryQuery(q, filters, sortField, sortAsc, page, pageSize), dateField, from, to);
        }

        List<DatePreset> presets = new ArrayList<>();
        if (!view.dateField().isEmpty()) {
            for (String p : AdminView.DATE_PRESETS) presets.add(new DatePreset(p, AdminView.datePresetLabel(p)));
        }

        model.addAttribute("siteScoped", def.isSiteScoped());
        model.addAttribute("canCreate", can(def, ObjectAccess.CREATE, siteId));
        model.addAttribute("canUpdate", can(def, ObjectAccess.UPDATE, siteId));
        model.addAttribute("canDelete", can(def, ObjectAccess.DELETE, siteId));
        model.addAttribute("canManage", objectAccess != null
            && objectAccess.access().can(io.blocktics.platform.security.PermissionNames.OBJECTS_DEFINITIONS_MANAGE));
        model.addAttribute("entrySiteName", active != null ? active.name() : null);
        model.addAttribute("siteNames", siteNames);
        model.addAttribute("objectDef", def);
        model.addAttribute("view", view);
        model.addAttribute("viewMode", mode);
        model.addAttribute("hasCustomView", !AdminView.LIST_TABLE.equals(view.list()));
        model.addAttribute("board", board);
        model.addAttribute("groupOptions", groupOptions);
        model.addAttribute("filterValue", filterValue);
        model.addAttribute("datePresets", presets);
        model.addAttribute("datePreset", datePreset);
        model.addAttribute("entries", entryPage.items());
        model.addAttribute("entryPage", entryPage);
        model.addAttribute("searchQuery", q != null ? q : "");
        model.addAttribute("currentUrl", request.getRequestURI() + (request.getQueryString() != null ? "?" + request.getQueryString() : ""));
        model.addAttribute("pageTitle", def.getPluralName());
        return "objects/entries-list";
    }

    /** Opciones de un campo de selección del objeto (vacío si no lo es). */
    private static List<String> selectOptions(ObjectDefinition def, String field) {
        if (field == null || field.isEmpty()) return List.of();
        for (Map<String, Object> f : def.getFields()) {
            if (field.equals(f.get("name")) && "select".equals(f.get("type")) && f.get("options") instanceof List<?> opts) {
                return opts.stream().filter(Objects::nonNull).map(Object::toString).toList();
            }
        }
        return List.of();
    }

    /**
     * Cambio rápido desde la lista: un interruptor (campo sí/no) o el valor de «Agrupar por» (mover en el tablero).
     * Solo para los campos que la vista de gestión permite. Con {@code fetch} responde 204; si no, vuelve a la lista.
     */
    @PostMapping("/{code}/entries/{entryId}/quick")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> quickUpdate(@PathVariable String code,
                                            @PathVariable UUID entryId,
                                            @RequestParam String field,
                                            @RequestParam(required = false) String value,
                                            @RequestParam(required = false) String back,
                                            @RequestHeader(value = "X-Requested-With", required = false) String requestedWith,
                                            RedirectAttributes redirectAttrs) {
        boolean ajax = requestedWith != null && !requestedWith.isBlank();
        String backUrl = safeBack(code, back);
        try {
            ObjectDefinition def = definitionService.findByCode(code)
                .filter(ObjectDefinition::isPublished)
                .orElseThrow(() -> new IllegalArgumentException("Objeto no encontrado."));
            require(def, ObjectAccess.UPDATE, entrySite(def, entryId));
            AdminView view = AdminView.of(def.getAdminView(), def.getFields());
            if (!view.isQuickEditable(field)) {
                throw new IllegalArgumentException("Ese campo no se puede cambiar desde la lista.");
            }
            Object newValue;
            if (field.equals(view.groupBy())) {
                if (value == null || !selectOptions(def, field).contains(value)) {
                    throw new IllegalArgumentException("Valor no válido para «" + view.fieldLabel(field) + "».");
                }
                newValue = value;
            } else {
                newValue = "true".equalsIgnoreCase(value) || "on".equalsIgnoreCase(value);
            }
            Map<String, Object> values = new HashMap<>();
            values.put(field, newValue);
            if (entryService.updateEntry(code, entryId, values).isEmpty()) {
                throw new IllegalArgumentException("Registro no encontrado.");
            }
            if (ajax) return ResponseEntity.noContent().build();
            redirectAttrs.addFlashAttribute("successMessage", "Cambio guardado.");
        } catch (AccessDeniedException e) {
            throw e;
        } catch (Exception e) {
            if (ajax) return ResponseEntity.status(HttpStatus.BAD_REQUEST).build();
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
        }
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(backUrl)).build();
    }

    /** Vuelta a la lista conservando filtros; solo rutas de la lista de este objeto. */
    static String safeBack(String code, String back) {
        String list = "/admin/objects/" + code + "/entries";
        if (back == null || back.isBlank()) return list;
        String b = back.trim();
        boolean sameList = b.equals(list) || b.startsWith(list + "?");
        if (!sameList || b.contains("//") || b.contains("\\") || b.contains("\r") || b.contains("\n")) return list;
        return b;
    }

    // ── Vista de gestión (cómo se listan y editan los registros) ───────────

    @GetMapping("/{id}/view")
    public String viewForm(@PathVariable UUID id, Model model, RedirectAttributes redirectAttrs) {
        Optional<ObjectDefinition> defOpt = definitionService.findById(id);
        if (defOpt.isEmpty()) {
            redirectAttrs.addFlashAttribute("errorMessage", "Objeto no encontrado.");
            return "redirect:/admin/objects";
        }
        ObjectDefinition def = defOpt.get();
        model.addAttribute("objectDef", def);
        model.addAttribute("view", AdminView.of(def.getAdminView(), def.getFields()));
        model.addAttribute("pageTitle", "Vista de gestión: " + def.getPluralName());
        return "objects/view-config";
    }

    @PostMapping("/{id}/view")
    public String saveView(@PathVariable UUID id,
                           @RequestParam Map<String, String> params,
                           @RequestParam(name = "toggles", required = false) List<String> toggles,
                           @RequestParam(name = "badges", required = false) List<String> badges,
                           @RequestParam(name = "details", required = false) List<String> details,
                           @RequestParam(name = "money", required = false) List<String> money,
                           RedirectAttributes redirectAttrs) {
        Map<String, Object> raw = new LinkedHashMap<>();
        for (String key : List.of("list", "title", "subtitle", "image", "date", "groupBy", "sort", "sortDirection",
                                  "phone", "phoneCountryCode", "menuLabel")) {
            String v = params.get(key);
            if (v != null && !v.isBlank()) raw.put(key, v.trim());
        }
        raw.put("toggles", toggles != null ? toggles : List.of());
        raw.put("badges", badges != null ? badges : List.of());
        raw.put("details", details != null ? details : List.of());
        raw.put("money", money != null ? money : List.of());
        raw.put("sections", AdminView.parseSectionsText(params.get("sectionsText")));
        raw.put("labels", AdminView.parseLabelsText(params.get("labelsText")));
        raw.put("menu", "true".equals(params.get("menu")));
        try {
            ObjectDefinition saved = definitionService.updateAdminView(id, raw);
            redirectAttrs.addFlashAttribute("successMessage", "Vista de gestión guardada.");
            return saved.isPublished()
                ? "redirect:/admin/objects/" + saved.getCode() + "/entries"
                : "redirect:/admin/objects/" + id + "/view";
        } catch (IllegalArgumentException e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/objects/" + id + "/view";
        }
    }

    @GetMapping("/{code}/entries/new")
    @PreAuthorize("isAuthenticated()")
    public String newEntryForm(@PathVariable String code, HttpSession session, Model model, RedirectAttributes redirectAttrs) {
        Optional<ObjectDefinition> defOpt = definitionService.findByCode(code);
        if (defOpt.isEmpty() || !defOpt.get().isPublished()) {
            redirectAttrs.addFlashAttribute("errorMessage", "Objeto no encontrado o aún no publicado.");
            return "redirect:/admin/objects";
        }
        if (!can(defOpt.get(), ObjectAccess.CREATE, null)
                && (objectAccess == null || !defOpt.get().isSiteScoped()
                    || objectAccess.access().sitesWhere(io.blocktics.platform.security.PermissionNames.object(code, ObjectAccess.CREATE)).isEmpty())) {
            throw new AccessDeniedException("No tienes permiso para crear " + defOpt.get().getPluralName() + ".");
        }
        populateEntryFormModel(model, defOpt.get(), Map.of(), null);
        populateSiteField(model, defOpt.get(), session, null);
        return "objects/entry-form";
    }

    /** Selector «Sitio» del formulario para objetos por sitio; por defecto, el sitio activo. */
    private void populateSiteField(Model model, ObjectDefinition def, HttpSession session, Object currentSiteId) {
        List<SiteSummary> sites = def.isSiteScoped() ? sites() : List.of();
        String selected = currentSiteId != null ? currentSiteId.toString() : null;
        if (selected == null && def.isSiteScoped()) {
            SiteSummary active = activeSite(session, sites);
            selected = active != null ? active.id().toString() : null;
        }
        model.addAttribute("siteScoped", def.isSiteScoped() && !sites.isEmpty());
        model.addAttribute("siteOptions", sites);
        model.addAttribute("selectedSiteId", selected);
    }

    @PostMapping("/{code}/entries")
    @PreAuthorize("isAuthenticated()")
    public String createEntry(@PathVariable String code,
                              @RequestParam Map<String, String> allParams,
                              HttpServletRequest request,
                              RedirectAttributes redirectAttrs) {
        try {
            Map<String, Object> values = new LinkedHashMap<>(allParams);
            UUID siteId = null;
            if (entryService.isSiteScoped(code)) {
                List<SiteSummary> sites = sites();
                siteId = chosenSite(allParams, sites)
                    .orElseGet(() -> {
                        SiteSummary active = activeSite(request.getSession(false), sites);
                        return active != null ? active.id() : null;
                    });
            }
            require(publishedOrFail(code), ObjectAccess.CREATE, siteId);
            Map<String, Object> created = entryService.createEntry(null, siteId, code, values);
            if (created.get("id") != null) {
                syncManyToManyFromRequest(code, UUID.fromString(created.get("id").toString()), request);
            }
            redirectAttrs.addFlashAttribute("successMessage", "Registro creado correctamente.");
            return "redirect:/admin/objects/" + code + "/entries";
        } catch (AccessDeniedException e) {
            throw e;
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/objects/" + code + "/entries/new";
        }
    }

    @GetMapping("/{code}/entries/{entryId}/edit")
    @PreAuthorize("isAuthenticated()")
    public String editEntryForm(@PathVariable String code,
                                @PathVariable UUID entryId,
                                HttpSession session,
                                Model model,
                                RedirectAttributes redirectAttrs) {
        Optional<ObjectDefinition> defOpt = definitionService.findByCode(code);
        if (defOpt.isEmpty() || !defOpt.get().isPublished()) {
            return "redirect:/admin/objects";
        }
        Optional<Map<String, Object>> entryOpt = entryService.getEntry(code, entryId);
        if (entryOpt.isEmpty()) {
            redirectAttrs.addFlashAttribute("errorMessage", "Registro no encontrado.");
            return "redirect:/admin/objects/" + code + "/entries";
        }
        require(defOpt.get(), ObjectAccess.UPDATE, defOpt.get().isSiteScoped() ? ObjectAccess.siteOf(entryOpt.get()) : null);
        populateEntryFormModel(model, defOpt.get(), entryOpt.get(), entryId);
        populateSiteField(model, defOpt.get(), session, entryOpt.get().get("site_id"));
        return "objects/entry-form";
    }

    @PostMapping("/{code}/entries/{entryId}")
    @PreAuthorize("isAuthenticated()")
    public String updateEntry(@PathVariable String code,
                              @PathVariable UUID entryId,
                              @RequestParam Map<String, String> allParams,
                              HttpServletRequest request,
                              RedirectAttributes redirectAttrs) {
        try {
            ObjectDefinition target = publishedOrFail(code);
            require(target, ObjectAccess.UPDATE, entrySite(target, entryId));
            Optional<UUID> movedTo = target.isSiteScoped() ? chosenSite(allParams, sites()) : Optional.empty();
            if (movedTo.isPresent()) {
                // Pasar el registro a otro sitio pide poder editar también en ese sitio.
                require(target, ObjectAccess.UPDATE, movedTo.get());
            }
            Map<String, Object> values = new LinkedHashMap<>(allParams);
            definitionService.findByCode(code).ifPresent(def -> {
                for (Map<String, Object> f : def.getFields()) {
                    if ("boolean".equals(f.get("type")) && f.get("name") != null) {
                        values.putIfAbsent(f.get("name").toString(), false);
                    }
                }
            });
            entryService.updateEntry(code, entryId, values);
            if (entryService.isSiteScoped(code)) {
                Optional<UUID> site = chosenSite(allParams, sites());
                if (site.isPresent()) {
                    entryService.assignSite(code, entryId, site.get());
                }
            }
            syncManyToManyFromRequest(code, entryId, request);
            redirectAttrs.addFlashAttribute("successMessage", "Registro actualizado correctamente.");
            return "redirect:/admin/objects/" + code + "/entries";
        } catch (AccessDeniedException e) {
            throw e;
        } catch (Exception e) {
            redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/objects/" + code + "/entries/" + entryId + "/edit";
        }
    }

    private void syncManyToManyFromRequest(String code, UUID sourceEntryId, HttpServletRequest request) {
        definitionService.findByCode(code).ifPresent(def -> {
            List<ObjectRelationship> m2mRels = definitionService.findOutgoingRelationships(def.getId()).stream()
                .filter(r -> r.getRelationshipType() == ObjectRelationship.RelationshipType.MANY_TO_MANY
                        && Boolean.TRUE.equals(r.getAppliedToDb()))
                .toList();
            for (ObjectRelationship rel : m2mRels) {
                String[] rawIds = request.getParameterValues("m2m_" + rel.getId());
                List<UUID> targetIds = new ArrayList<>();
                if (rawIds != null) {
                    for (String raw : rawIds) {
                        if (raw != null && !raw.isBlank()) {
                            targetIds.add(UUID.fromString(raw.trim()));
                        }
                    }
                }
                entryService.syncManyToMany(rel.getId(), sourceEntryId, targetIds);
            }
        });
    }

    @PostMapping("/{code}/entries/{entryId}/delete")
    @PreAuthorize("isAuthenticated()")
    public String deleteEntry(@PathVariable String code,
                              @PathVariable UUID entryId,
                              RedirectAttributes redirectAttrs) {
        Optional<ObjectDefinition> found = definitionService.findByCode(code).filter(ObjectDefinition::isPublished);
        if (found.isEmpty()) {
            redirectAttrs.addFlashAttribute("errorMessage", "Objeto no encontrado o aún no publicado.");
            return "redirect:/admin/objects";
        }
        require(found.get(), ObjectAccess.DELETE, entrySite(found.get(), entryId));
        entryService.deleteEntry(code, entryId);
        redirectAttrs.addFlashAttribute("successMessage", "Registro eliminado.");
        return "redirect:/admin/objects/" + code + "/entries";
    }

    private void populateStudioModel(Model model, ObjectDefinition obj, String fieldsJson, boolean isEdit) {
        List<ObjectDefinition> allObjects = definitionService.findAll();
        Map<UUID, ObjectDefinition> objectMap = allObjects.stream()
            .collect(Collectors.toMap(ObjectDefinition::getId, o -> o));

        model.addAttribute("objectDef", obj);
        model.addAttribute("fieldsJson", fieldsJson);
        model.addAttribute("isEdit", isEdit);
        model.addAttribute("allObjects", allObjects);
        model.addAttribute("objectMap", objectMap);
        model.addAttribute("outgoingRels", isEdit ? definitionService.findOutgoingRelationships(obj.getId()) : List.of());
        model.addAttribute("incomingRels", isEdit ? definitionService.findIncomingRelationships(obj.getId()) : List.of());
        model.addAttribute("pageTitle", isEdit ? "Objeto: " + obj.getName() : "Nuevo Objeto Dinámico");
    }

    private void populateEntryFormModel(Model model, ObjectDefinition def, Map<String, Object> entry, UUID entryId) {
        List<ObjectRelationship> incomingFks = definitionService.findIncomingRelationships(def.getId()).stream()
            .filter(r -> r.getRelationshipType() == ObjectRelationship.RelationshipType.ONE_TO_MANY && Boolean.TRUE.equals(r.getAppliedToDb()))
            .toList();

        Map<UUID, List<Map<String, Object>>> parentOptions = new LinkedHashMap<>();
        Map<UUID, String> parentDisplayField = new LinkedHashMap<>();
        for (ObjectRelationship rel : incomingFks) {
            definitionService.findById(rel.getSourceObjectId()).ifPresent(parentDef -> {
                if (parentDef.isPublished()) {
                    parentOptions.put(rel.getId(), entryService.listEntries(parentDef.getCode()));
                    String firstField = !parentDef.getFields().isEmpty()
                        ? parentDef.getFields().get(0).get("name").toString()
                        : "id";
                    parentDisplayField.put(rel.getId(), firstField);
                }
            });
        }

        List<ObjectRelationship> outgoingM2m = definitionService.findOutgoingRelationships(def.getId()).stream()
            .filter(r -> r.getRelationshipType() == ObjectRelationship.RelationshipType.MANY_TO_MANY && Boolean.TRUE.equals(r.getAppliedToDb()))
            .toList();

        Map<UUID, List<Map<String, Object>>> m2mOptions = new LinkedHashMap<>();
        Map<UUID, String> m2mDisplayField = new LinkedHashMap<>();
        Map<UUID, Set<UUID>> m2mSelected = new LinkedHashMap<>();
        for (ObjectRelationship rel : outgoingM2m) {
            definitionService.findById(rel.getTargetObjectId()).ifPresent(targetDef -> {
                if (targetDef.isPublished()) {
                    m2mOptions.put(rel.getId(), entryService.listEntries(targetDef.getCode()));
                    String firstField = !targetDef.getFields().isEmpty()
                        ? targetDef.getFields().get(0).get("name").toString()
                        : "id";
                    m2mDisplayField.put(rel.getId(), firstField);
                    m2mSelected.put(rel.getId(), entryId != null ? entryService.getManyToManyTargetIds(rel.getId(), entryId) : Set.of());
                }
            });
        }

        AdminView view = AdminView.of(def.getAdminView(), def.getFields());
        model.addAttribute("view", view);
        model.addAttribute("formSections", view.resolveSections(def.getFields()));
        model.addAttribute("objectDef", def);
        model.addAttribute("entry", entry);
        model.addAttribute("entryId", entryId);
        model.addAttribute("isEdit", entryId != null);
        model.addAttribute("incomingFks", incomingFks);
        model.addAttribute("parentOptions", parentOptions);
        model.addAttribute("parentDisplayField", parentDisplayField);
        model.addAttribute("outgoingM2m", outgoingM2m);
        model.addAttribute("m2mOptions", m2mOptions);
        model.addAttribute("m2mDisplayField", m2mDisplayField);
        model.addAttribute("m2mSelected", m2mSelected);
        model.addAttribute("pageTitle", (entryId != null ? "Editar " : "Nuevo ") + def.getName());
    }
}
