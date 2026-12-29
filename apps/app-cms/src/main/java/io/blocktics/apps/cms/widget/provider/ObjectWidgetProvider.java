package io.blocktics.apps.cms.widget.provider;

import io.blocktics.apps.cms.widget.PublicWorkflowLinks;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import io.blocktics.platform.api.ObjectDataAPI;
import io.blocktics.platform.widget.PageWidgetDefinition;
import io.blocktics.platform.widget.PageWidgetDefinition.ConfigField;
import io.blocktics.platform.widget.PageWidgetProvider;
import io.blocktics.platform.widget.PageWidgetRenderContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Proveedor de widgets de Objetos Dinámicos ({@code object-list} y {@code object-detail})
 * potenciados para operar como vistas de Micro-Aplicaciones junto a Flujos de Trabajo (ADR-0055).
 */
@Component
public class ObjectWidgetProvider implements PageWidgetProvider {

    private static final Logger log = LoggerFactory.getLogger(ObjectWidgetProvider.class);
    private static final Pattern SAFE_WORKFLOW_SLUG = Pattern.compile("^[a-z0-9][a-z0-9_-]{0,100}$");
    private static final Pattern SAFE_PARAM_NAME = Pattern.compile("^[A-Za-z0-9_-]{1,40}$");
    private static final int MAX_URL_FILTER_VALUE_LENGTH = 200;
    private static final int MAX_PAGE_LINKS = 20;
    private static final ObjectMapper JSON = new ObjectMapper();

    private final ObjectDataAPI objectDataAPI;

    public ObjectWidgetProvider() {
        this((ObjectDataAPI) null);
    }

    @Autowired
    public ObjectWidgetProvider(ObjectProvider<ObjectDataAPI> objectDataAPIProvider) {
        this(objectDataAPIProvider != null ? objectDataAPIProvider.getIfAvailable() : null);
    }

    public ObjectWidgetProvider(ObjectDataAPI objectDataAPI) {
        this.objectDataAPI = objectDataAPI;
    }

    @Override
    public int order() {
        return 30;
    }

    @Override
    public List<PageWidgetDefinition> definitions() {
        return List.of(objectList(), objectDetail());
    }

    @Override
    public void enrichConfig(String widgetCode, Map<String, Object> mergedConfig) {
        if ("object-list".equals(widgetCode)) {
            Object layout = mergedConfig.get("layout");
            String layoutStr = layout != null ? layout.toString().trim().toLowerCase(Locale.ROOT) : "cards";
            mergedConfig.put("isTable", "table".equals(layoutStr));
            mergedConfig.put("isList", "list".equals(layoutStr));
            mergedConfig.put("isCards", !"table".equals(layoutStr) && !"list".equals(layoutStr));
        }
    }

    @Override
    public void enrichContext(String widgetCode,
                              PageWidgetRenderContext renderContext,
                              Map<String, Object> templateContext) {
        enrichContextWithApi(widgetCode, renderContext, templateContext, this.objectDataAPI);
    }

    public void enrichContextWithApi(String widgetCode,
                                     PageWidgetRenderContext renderContext,
                                     Map<String, Object> templateContext,
                                     ObjectDataAPI api) {
        if ("object-list".equals(widgetCode)) {
            populateObjectList(templateContext, renderContext, api);
        } else if ("object-detail".equals(widgetCode)) {
            populateObjectDetail(templateContext, renderContext, api);
        }
    }

    /**
     * Sitio por el que se filtran los objetos «por sitio»: el que se está mostrando, salvo que el widget
     * pida todos los sitios ({@code allSites}, p. ej. una página privada de gestión en el portal del grupo).
     */
    /**
     * Clave interna del config (la pone {@code PageWidgetRenderService}): {@code true} si quien ve la página puede
     * editar registros de cualquier sitio. Sin ella, los registros de otro sitio no llevan acción por registro.
     */
    public static final String CROSS_SITE_UPDATE = "_crossSiteUpdate";

    private UUID siteFilter(PageWidgetRenderContext renderContext) {
        return isTrue(renderContext.config() != null ? renderContext.config().get("allSites") : null)
                ? null
                : renderContext.siteId();
    }

    private void populateObjectList(Map<String, Object> ctx,
                                    PageWidgetRenderContext renderContext,
                                    ObjectDataAPI api) {
        ctx.put("hasObject", false);
        ctx.put("hasEntries", false);
        ctx.put("entryCount", 0);
        ctx.put("pageEntryCount", 0);
        ctx.put("fields", List.of());
        ctx.put("entries", List.of());
        ctx.put("filterValues", Map.of());
        ctx.put("hasPagination", false);
        ctx.put("pagination", Map.of());
        ctx.put("hasCreateWorkflow", false);
        ctx.put("createWorkflowEmbedUrl", "");
        ctx.put("hasRowAction", false);
        ctx.put("hasMicroAppModal", false);
        ctx.put("searchQuery", renderContext.queryParam("q"));

        String objectCode = renderContext.configString("objectCode", "");
        if (api == null || objectCode.isEmpty()) {
            return;
        }

        String createSlug = sanitizeWorkflowSlug(renderContext.configString("createWorkflowSlug", ""));
        String rowActionSlug = sanitizeWorkflowSlug(renderContext.configString("rowActionWorkflowSlug", ""));
        if (!createSlug.isEmpty()) {
            ctx.put("hasCreateWorkflow", true);
            ctx.put("createWorkflowEmbedUrl", PublicWorkflowLinks.withSiteInstance("/w/" + createSlug + "/embed?objectCode=" + objectCode, renderContext.instanceId(), renderContext.siteId()));
        }
        if (!rowActionSlug.isEmpty()) {
            ctx.put("hasRowAction", true);
        }
        ctx.put("hasMicroAppModal", !createSlug.isEmpty() || !rowActionSlug.isEmpty());

        UUID instanceId = renderContext.instanceId();
        UUID siteFilter = siteFilter(renderContext);
        try {
            Optional<ObjectDataAPI.ObjectSummary> objOpt = api.findPublishedObject(instanceId, objectCode);
            if (objOpt.isEmpty()) {
                return;
            }
            ObjectDataAPI.ObjectSummary obj = objOpt.get();
            ctx.put("object", objectMap(obj));
            ctx.put("hasObject", true);

            List<Map<String, Object>> normalizedFields = normalizeFields(obj.fields());
            ctx.put("fields", normalizedFields);
            Map<String, String> typesByField = new LinkedHashMap<>();
            for (Map<String, Object> nf : normalizedFields) {
                typesByField.put(nf.get("name").toString(), nf.get("type").toString());
            }

            String detailPageUrl = renderContext.configString("detailPageUrl", "");
            String detailLookupField = renderContext.configString("detailLookupField", "").trim().toLowerCase(Locale.ROOT);
            if (!detailLookupField.isEmpty()) {
                String dlType = typesByField.get(detailLookupField);
                if (dlType == null || "repeatable".equals(dlType)) {
                    detailLookupField = "";
                }
            }
            String detailLookupParam = renderContext.configString("detailLookupParam", "");
            if (detailLookupParam.isEmpty() || !SAFE_PARAM_NAME.matcher(detailLookupParam).matches()) {
                detailLookupParam = !detailLookupField.isEmpty() && SAFE_PARAM_NAME.matcher(detailLookupField).matches()
                        ? detailLookupField : "";
            }
            String searchQuery = renderContext.queryParam("q");
            int pageSize = parseLimit(renderContext.config().get("limit"), 12);
            boolean paginate = isTrue(renderContext.config().get("paginate"));
            String pageParam = renderContext.configString("pageParam", "page");
            if (!SAFE_PARAM_NAME.matcher(pageParam).matches()) {
                pageParam = "page";
            }
            int requestedPage = paginate ? parsePositiveInt(renderContext.queryParam(pageParam), 1) : 1;

            Map<String, String> filterValues = new LinkedHashMap<>();
            List<ObjectDataAPI.EntryFilter> filters = resolveFilters(renderContext, typesByField, filterValues, objectCode);
            ctx.put("filterValues", filterValues);

            String sortField = resolveSortField(renderContext.configString("sortField", ""), typesByField, objectCode);
            boolean sortAscending = "asc".equalsIgnoreCase(renderContext.configString("sortDirection", "desc"));

            ObjectDataAPI.EntryQuery query = new ObjectDataAPI.EntryQuery(
                    searchQuery.isEmpty() ? null : searchQuery,
                    filters,
                    sortField,
                    sortAscending,
                    requestedPage - 1,
                    pageSize);
            // ADR-0057 §15: «lista.campo» que guarda el código del sitio (p. ej. items.marca) → también los
            // registros de otros sitios que lo nombran.
            String siteItemField = siteFilter != null ? renderContext.configString("siteItemField", "").trim() : "";
            String siteCode = renderContext.siteCode() != null ? renderContext.siteCode() : "";
            boolean crossSite = !siteItemField.isEmpty() && !siteCode.isEmpty();
            ObjectDataAPI.EntryPage result = crossSite
                    ? api.queryEntries(instanceId, siteFilter, objectCode, query, siteItemField, siteCode)
                    : api.queryEntries(instanceId, siteFilter, objectCode, query);
            if (paginate && result.total() > 0 && requestedPage > result.totalPages()) {
                // Página fuera de rango (p. ej. tras cambiar un filtro): mostrar la última
                query = new ObjectDataAPI.EntryQuery(query.search(), filters, sortField, sortAscending, result.totalPages() - 1, pageSize);
                result = crossSite
                        ? api.queryEntries(instanceId, siteFilter, objectCode, query, siteItemField, siteCode)
                        : api.queryEntries(instanceId, siteFilter, objectCode, query);
            }
            boolean crossSiteUpdate = isTrue(renderContext.config().get(CROSS_SITE_UPDATE));

            List<Map<String, Object>> formattedEntries = new ArrayList<>();
            int offset = result.page() * result.size();
            for (Map<String, Object> row : result.items() != null ? result.items() : List.<Map<String, Object>>of()) {
                Map<String, Object> entry = formatObjectEntry(row, normalizedFields, obj.name(), offset + formattedEntries.size() + 1);
                String idStr = entry.get("id") != null ? entry.get("id").toString() : "";
                boolean otherSite = crossSite && row.get("site_id") != null
                        && !siteFilter.toString().equals(row.get("site_id").toString());
                entry.put("_otherSite", otherSite);
                if (!detailPageUrl.isEmpty() && !idStr.isEmpty() && isSafeUrl(detailPageUrl)) {
                    String lookupVal = !detailLookupField.isEmpty() && !detailLookupParam.isEmpty() && entry.get(detailLookupField) != null
                            ? entry.get(detailLookupField).toString().trim()
                            : "";
                    String sep = detailPageUrl.contains("?") ? "&" : "?";
                    if (!lookupVal.isEmpty()) {
                        entry.put("_detailUrl", detailPageUrl + sep
                                + URLEncoder.encode(detailLookupParam, StandardCharsets.UTF_8) + "="
                                + URLEncoder.encode(lookupVal, StandardCharsets.UTF_8));
                    } else {
                        entry.put("_detailUrl", detailPageUrl + sep + "entryId=" + idStr);
                    }
                } else {
                    entry.put("_detailUrl", "");
                }
                if (!rowActionSlug.isEmpty() && !idStr.isEmpty() && (!otherSite || crossSiteUpdate)) {
                    entry.put("_rowActionUrl", PublicWorkflowLinks.withSiteInstance("/w/" + rowActionSlug + "/embed?objectCode=" + objectCode + "&entryId=" + idStr, instanceId, renderContext.siteId()));
                } else {
                    entry.put("_rowActionUrl", "");
                }
                formattedEntries.add(entry);
            }

            ctx.put("entries", formattedEntries);
            ctx.put("hasEntries", !formattedEntries.isEmpty());
            ctx.put("entryCount", result.total());
            ctx.put("pageEntryCount", formattedEntries.size());
            if (paginate) {
                Map<String, Object> pagination = buildPagination(result, renderContext.queryParams(), pageParam);
                ctx.put("pagination", pagination);
                ctx.put("hasPagination", result.totalPages() > 1);
            }
        } catch (Exception e) {
            log.warn("No se pudo cargar registros del objeto dinámico '{}': {}", objectCode, e.toString());
        }
    }

    /**
     * Construye los filtros del listado a partir de la configuración. Lista blanca: solo se aplican
     * campos declarados en el objeto (y no repetibles), y solo se leen de la URL los parámetros que
     * la configuración declara explícitamente ({@code filters[].param} o {@code urlFilterFields}).
     *
     * <ul>
     *   <li>{@code filterField}/{@code filterValue}: filtro fijo heredado (compatibilidad).</li>
     *   <li>{@code filters}: lista {@code [{field, value?, param?}]} (o su JSON en texto). Si hay
     *       {@code param} y la URL lo trae, gana el valor de la URL; si no, se usa {@code value}.</li>
     *   <li>{@code urlFilterFields}: atajo {@code "categoria,marca"} = {@code {field: x, param: x}}.</li>
     * </ul>
     */
    private List<ObjectDataAPI.EntryFilter> resolveFilters(PageWidgetRenderContext renderContext,
                                                           Map<String, String> typesByField,
                                                           Map<String, String> filterValues,
                                                           String objectCode) {
        Map<String, String> byField = new LinkedHashMap<>();

        String legacyField = renderContext.configString("filterField", "");
        String legacyValue = renderContext.configString("filterValue", "");
        if (!legacyField.isEmpty() && !legacyValue.isEmpty()) {
            putFilter(byField, typesByField, legacyField, legacyValue, objectCode);
        }

        for (Map<String, Object> spec : readFilterSpecs(renderContext.config().get("filters"))) {
            String field = spec.get("field") != null ? spec.get("field").toString().trim() : "";
            if (field.isEmpty()) continue;
            String value = spec.get("value") != null ? spec.get("value").toString().trim() : "";
            String param = spec.get("param") != null ? spec.get("param").toString().trim() : "";
            String fromUrl = urlFilterValue(renderContext, param);
            putFilter(byField, typesByField, field, !fromUrl.isEmpty() ? fromUrl : value, objectCode);
        }

        String urlFields = renderContext.configString("urlFilterFields", "");
        if (!urlFields.isEmpty()) {
            for (String raw : urlFields.split(",")) {
                String field = raw.trim();
                if (field.isEmpty()) continue;
                String fromUrl = urlFilterValue(renderContext, field);
                if (!fromUrl.isEmpty()) {
                    putFilter(byField, typesByField, field, fromUrl, objectCode);
                }
            }
        }

        List<ObjectDataAPI.EntryFilter> filters = new ArrayList<>();
        for (Map.Entry<String, String> e : byField.entrySet()) {
            filters.add(new ObjectDataAPI.EntryFilter(e.getKey(), e.getValue()));
            filterValues.put(e.getKey(), e.getValue());
        }
        return filters;
    }

    private void putFilter(Map<String, String> byField, Map<String, String> typesByField,
                           String rawField, String value, String objectCode) {
        String field = rawField.trim().toLowerCase(Locale.ROOT);
        if (value == null || value.isBlank()) {
            return;
        }
        String type = typesByField.get(field);
        if (type == null || "repeatable".equals(type)) {
            log.debug("object-list '{}': filtro ignorado por campo no permitido '{}'", objectCode, field);
            return;
        }
        byField.put(field, value.trim());
    }

    private String urlFilterValue(PageWidgetRenderContext renderContext, String param) {
        if (param == null || param.isEmpty() || !SAFE_PARAM_NAME.matcher(param).matches()) {
            return "";
        }
        String v = renderContext.queryParam(param);
        return v.length() > MAX_URL_FILTER_VALUE_LENGTH ? "" : v;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> readFilterSpecs(Object raw) {
        if (raw == null) {
            return List.of();
        }
        Object source = raw;
        if (raw instanceof String str) {
            if (str.isBlank()) return List.of();
            try {
                source = JSON.readValue(str, List.class);
            } catch (Exception e) {
                log.debug("object-list: 'filters' no es JSON válido: {}", e.getMessage());
                return List.of();
            }
        }
        List<Map<String, Object>> specs = new ArrayList<>();
        if (source instanceof Collection<?> col) {
            for (Object o : col) {
                if (o instanceof Map<?, ?> m) {
                    specs.add((Map<String, Object>) m);
                }
            }
        }
        return specs;
    }

    private String resolveSortField(String raw, Map<String, String> typesByField, String objectCode) {
        String field = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (field.isEmpty()) {
            return null;
        }
        if ("created_at".equals(field) || "updated_at".equals(field)) {
            return field;
        }
        String type = typesByField.get(field);
        if (type == null || "repeatable".equals(type)) {
            log.debug("object-list '{}': orden ignorado por campo no permitido '{}'", objectCode, field);
            return null;
        }
        return field;
    }

    private Map<String, Object> buildPagination(ObjectDataAPI.EntryPage result,
                                                Map<String, String> queryParams,
                                                String pageParam) {
        int current = result.page() + 1;
        int totalPages = Math.max(1, result.totalPages());
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("page", current);
        p.put("totalPages", totalPages);
        p.put("total", result.total());
        p.put("pageSize", result.size());
        p.put("hasPrev", current > 1);
        p.put("hasNext", current < totalPages);
        p.put("prevUrl", current > 1 ? pageUrl(queryParams, pageParam, current - 1) : "");
        p.put("nextUrl", current < totalPages ? pageUrl(queryParams, pageParam, current + 1) : "");
        List<Map<String, Object>> pages = new ArrayList<>();
        if (totalPages <= MAX_PAGE_LINKS) {
            for (int i = 1; i <= totalPages; i++) {
                Map<String, Object> link = new LinkedHashMap<>();
                link.put("number", i);
                link.put("url", pageUrl(queryParams, pageParam, i));
                link.put("isCurrent", i == current);
                pages.add(link);
            }
        }
        p.put("pages", pages);
        return p;
    }

    /** URL relativa ({@code ?a=1&page=2}) que conserva los parámetros actuales y cambia la página. */
    private String pageUrl(Map<String, String> queryParams, String pageParam, int page) {
        StringBuilder sb = new StringBuilder("?");
        if (queryParams != null) {
            for (Map.Entry<String, String> e : queryParams.entrySet()) {
                if (e.getKey() == null || e.getKey().equals(pageParam) || e.getValue() == null) continue;
                sb.append(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8))
                  .append('=')
                  .append(URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                  .append('&');
            }
        }
        sb.append(URLEncoder.encode(pageParam, StandardCharsets.UTF_8)).append('=').append(page);
        return sb.toString();
    }

    private void populateObjectDetail(Map<String, Object> ctx,
                                      PageWidgetRenderContext renderContext,
                                      ObjectDataAPI api) {
        ctx.put("hasObject", false);
        ctx.put("hasEntry", false);
        ctx.put("hasActionWorkflow", false);
        ctx.put("actionWorkflowEmbedUrl", "");

        String objectCode = renderContext.configString("objectCode", "");
        if (api == null || objectCode.isEmpty()) {
            return;
        }

        String rawEntryId = renderContext.configString("entryId", "");
        if (rawEntryId.isEmpty()) {
            rawEntryId = renderContext.queryParam("entryId");
        }
        String lookupField = renderContext.configString("lookupField", "").trim().toLowerCase(Locale.ROOT);
        String lookupParam = renderContext.configString("lookupParam", "");
        if (lookupParam.isEmpty() || !SAFE_PARAM_NAME.matcher(lookupParam).matches()) {
            lookupParam = SAFE_PARAM_NAME.matcher(lookupField).matches() ? lookupField : "";
        }
        String lookupValue = !lookupField.isEmpty() && !lookupParam.isEmpty()
                ? urlFilterValue(renderContext, lookupParam)
                : "";

        if (lookupValue.isEmpty() && rawEntryId.isEmpty()) {
            return;
        }

        UUID entryId = null;
        if (lookupValue.isEmpty()) {
            try {
                entryId = UUID.fromString(rawEntryId);
            } catch (IllegalArgumentException e) {
                return;
            }
        }

        UUID instanceId = renderContext.instanceId();
        UUID siteFilter = siteFilter(renderContext);
        try {
            Optional<ObjectDataAPI.ObjectSummary> objOpt = api.findPublishedObject(instanceId, objectCode);
            if (objOpt.isEmpty()) {
                return;
            }
            ObjectDataAPI.ObjectSummary obj = objOpt.get();
            ctx.put("object", objectMap(obj));
            ctx.put("hasObject", true);

            List<Map<String, Object>> normalizedFields = normalizeFields(obj.fields());

            Optional<Map<String, Object>> entryOpt = Optional.empty();
            if (!lookupValue.isEmpty()) {
                boolean allowedField = normalizedFields.stream()
                        .anyMatch(nf -> lookupField.equals(nf.get("name")) && !"repeatable".equals(nf.get("type")));
                if (allowedField) {
                    entryOpt = api.findFirstByField(instanceId, siteFilter, objectCode, lookupField, lookupValue);
                }
            }
            if (entryOpt.isEmpty() && !rawEntryId.isEmpty()) {
                try {
                    entryId = UUID.fromString(rawEntryId);
                    entryOpt = api.getEntry(instanceId, siteFilter, objectCode, entryId);
                } catch (IllegalArgumentException ignored) {
                    // rawEntryId no es UUID válido
                }
            }
            if (entryOpt.isEmpty()) {
                return;
            }
            Map<String, Object> formatted = formatObjectEntry(entryOpt.get(), normalizedFields, obj.name(), 1);
            ctx.put("entry", formatted);
            ctx.put("hasEntry", true);

            String resolvedId = formatted.get("id") != null ? formatted.get("id").toString() : (entryId != null ? entryId.toString() : "");
            String actionSlug = sanitizeWorkflowSlug(renderContext.configString("actionWorkflowSlug", ""));
            if (!actionSlug.isEmpty() && !resolvedId.isEmpty()) {
                ctx.put("hasActionWorkflow", true);
                ctx.put("actionWorkflowEmbedUrl", PublicWorkflowLinks.withSiteInstance("/w/" + actionSlug + "/embed?objectCode=" + objectCode + "&entryId=" + resolvedId, instanceId, renderContext.siteId()));
            }
        } catch (Exception e) {
            log.warn("No se pudo cargar detalle del objeto '{}' ({}): {}", objectCode, !lookupValue.isEmpty() ? lookupField + "=" + lookupValue : rawEntryId, e.toString());
        }
    }

    private Map<String, Object> objectMap(ObjectDataAPI.ObjectSummary obj) {
        Map<String, Object> objMap = new LinkedHashMap<>();
        objMap.put("code", obj.code());
        objMap.put("name", obj.name());
        objMap.put("pluralName", obj.pluralName());
        objMap.put("tableName", obj.tableName());
        return objMap;
    }

    private List<Map<String, Object>> normalizeFields(List<Map<String, Object>> schemaFields) {
        List<Map<String, Object>> normalized = new ArrayList<>();
        if (schemaFields == null) return normalized;
        for (Map<String, Object> f : schemaFields) {
            if (f.get("name") == null) continue;
            Map<String, Object> nf = new LinkedHashMap<>();
            nf.put("name", f.get("name").toString());
            nf.put("label", f.get("label") != null ? f.get("label").toString() : f.get("name").toString());
            String type = f.get("type") != null ? f.get("type").toString() : "text";
            nf.put("type", type);
            nf.put("isRepeatable", "repeatable".equals(type));
            nf.put("options", f.get("options") instanceof List<?> opts ? opts : List.of());
            nf.put("subFields", f.get("fields") instanceof List<?> sub ? sub : List.of());
            normalized.add(nf);
        }
        return normalized;
    }

    private Map<String, Object> formatObjectEntry(Map<String, Object> row,
                                                  List<Map<String, Object>> normalizedFields,
                                                  String objectName,
                                                  int index) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("id", row.get("id") != null ? row.get("id").toString() : "");

        List<Map<String, Object>> cells = new ArrayList<>();
        String autoTitle = "";
        String autoSubtitle = "";
        String autoImageUrl = "";

        for (Map<String, Object> nf : normalizedFields) {
            String fname = nf.get("name").toString();
            String flabel = nf.get("label").toString();
            String ftype = nf.get("type").toString();
            Object rawVal = row.get(fname);
            Map<String, Object> cell = new LinkedHashMap<>();
            cell.put("name", fname);
            cell.put("label", flabel);
            cell.put("type", ftype);
            String displayVal;
            if ("repeatable".equals(ftype)) {
                // Campos repetibles (JSONB): lista de mapas para {{#each campo}} en la plantilla
                List<Map<String, Object>> items = parseRepeatable(rawVal);
                entry.put(fname, items);
                displayVal = summarizeRepeatable(items);
                cell.put("items", items);
                cell.put("isRepeatable", true);
            } else {
                Object normalizedVal = normalizeObjectValue(rawVal);
                displayVal = formatDisplayValue(ftype, normalizedVal);
                entry.put(fname, normalizedVal != null ? normalizedVal : "");
                cell.put("items", List.of());
                cell.put("isRepeatable", false);
            }
            cell.put("value", displayVal);
            cell.put("hasValue", !displayVal.isEmpty());
            cells.add(cell);

            if (autoImageUrl.isEmpty() && "image".equals(ftype) && isSafeUrl(displayVal)) {
                autoImageUrl = displayVal;
            } else if (autoTitle.isEmpty() && !"image".equals(ftype) && !"file".equals(ftype)
                    && !"boolean".equals(ftype) && !"repeatable".equals(ftype) && !displayVal.isEmpty()) {
                autoTitle = displayVal;
            } else if (autoSubtitle.isEmpty() && !"image".equals(ftype) && !"file".equals(ftype)
                    && !"boolean".equals(ftype) && !"repeatable".equals(ftype) && !displayVal.isEmpty()) {
                autoSubtitle = displayVal;
            }
        }

        if (autoTitle.isEmpty()) {
            autoTitle = objectName + " #" + index;
        }
        entry.put("_title", autoTitle);
        entry.put("_subtitle", autoSubtitle);
        entry.put("_imageUrl", autoImageUrl);
        entry.put("cells", cells);
        return entry;
    }

    private String sanitizeWorkflowSlug(String slug) {
        if (slug == null || slug.isBlank()) return "";
        String lower = slug.trim().toLowerCase(Locale.ROOT);
        return SAFE_WORKFLOW_SLUG.matcher(lower).matches() ? lower : "";
    }

    private Object normalizeObjectValue(Object val) {
        if (val == null) return null;
        if (val instanceof java.sql.Date sqlDate) return sqlDate.toLocalDate().toString();
        if (val instanceof java.sql.Timestamp ts) return ts.toInstant().toString();
        if (val instanceof String || val instanceof Number || val instanceof Boolean) return val;
        return val.toString();
    }

    /**
     * Convierte el valor de un campo repetible (JSONB de PostgreSQL, texto JSON o lista ya
     * deserializada) en una lista de mapas. Un elemento escalar ({@code ["a.jpg","b.jpg"]}) se
     * expone como {@code {value: "a.jpg"}}. Un valor inválido produce una lista vacía.
     */
    List<Map<String, Object>> parseRepeatable(Object raw) {
        if (raw == null) {
            return List.of();
        }
        JsonNode node;
        try {
            if (raw instanceof Collection<?> || raw instanceof Map<?, ?>) {
                node = JSON.valueToTree(raw);
            } else {
                String text = raw.toString().trim(); // PGobject (jsonb) y String devuelven el JSON en toString()
                if (text.isEmpty()) {
                    return List.of();
                }
                node = JSON.readTree(text);
            }
        } catch (Exception e) {
            log.debug("Valor repetible no es JSON válido: {}", e.getMessage());
            return List.of();
        }
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<Map<String, Object>> items = new ArrayList<>();
        for (JsonNode el : node) {
            Map<String, Object> item = new LinkedHashMap<>();
            if (el.isObject()) {
                el.properties().forEach(f -> item.put(f.getKey(), jsonScalar(f.getValue())));
            } else if (!el.isNull()) {
                item.put("value", jsonScalar(el));
            } else {
                continue;
            }
            items.add(item);
        }
        return items;
    }

    private Object jsonScalar(JsonNode v) {
        if (v == null || v.isNull()) return "";
        if (v.isBoolean()) return v.booleanValue();
        if (v.isNumber()) return v.numberValue();
        if (v.isString()) return v.stringValue();
        return v.toString();
    }

    private String summarizeRepeatable(List<Map<String, Object>> items) {
        List<String> parts = new ArrayList<>();
        for (Map<String, Object> item : items) {
            Collection<String> values = new LinkedHashSet<>();
            for (Object v : item.values()) {
                String sv = v == null ? "" : v.toString().trim();
                if (!sv.isEmpty()) values.add(sv);
            }
            if (!values.isEmpty()) {
                parts.add(String.join(" · ", values));
            }
        }
        return String.join(", ", parts);
    }

    private String formatDisplayValue(String fieldType, Object normalizedVal) {
        if (normalizedVal == null) return "";
        if ("boolean".equals(fieldType)) {
            boolean b = normalizedVal instanceof Boolean boolVal
                    ? boolVal
                    : "true".equalsIgnoreCase(normalizedVal.toString());
            return b ? "Sí" : "No";
        }
        return normalizedVal.toString().trim();
    }

    private boolean isSafeUrl(String url) {
        if (url == null || url.isBlank()) return false;
        return url.startsWith("/") || url.startsWith("https://") || url.startsWith("http://");
    }

    private int parseLimit(Object raw, int defaultVal) {
        if (raw == null) return defaultVal;
        try {
            int parsed = Integer.parseInt(raw.toString().trim());
            return Math.max(1, Math.min(parsed, ObjectDataAPI.MAX_PAGE_SIZE));
        } catch (NumberFormatException e) {
            return defaultVal;
        }
    }

    private int parsePositiveInt(String raw, int defaultVal) {
        if (raw == null || raw.isBlank()) return defaultVal;
        try {
            int parsed = Integer.parseInt(raw.trim());
            return parsed >= 1 ? Math.min(parsed, 100_000) : defaultVal;
        } catch (NumberFormatException e) {
            return defaultVal;
        }
    }

    private boolean isTrue(Object raw) {
        if (raw instanceof Boolean b) return b;
        return raw != null && ("true".equalsIgnoreCase(raw.toString().trim()) || "on".equalsIgnoreCase(raw.toString().trim()));
    }

    private PageWidgetDefinition objectList() {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("objectCode", "");
        defaults.put("title", "");
        defaults.put("subtitle", "");
        defaults.put("layout", "cards");
        defaults.put("limit", 12);
        defaults.put("allowSearch", false);
        defaults.put("filterField", "");
        defaults.put("filterValue", "");
        defaults.put("filters", List.of());
        defaults.put("urlFilterFields", "");
        defaults.put("sortField", "");
        defaults.put("sortDirection", "desc");
        defaults.put("paginate", false);
        defaults.put("allSites", false);
        defaults.put("pageParam", "page");
        defaults.put("detailPageUrl", "");
        defaults.put("detailLookupField", "");
        defaults.put("detailLookupParam", "");
        defaults.put("createWorkflowSlug", "");
        defaults.put("createButtonLabel", "+ Nuevo registro");
        defaults.put("rowActionWorkflowSlug", "");
        defaults.put("rowActionLabel", "Gestionar");
        defaults.put("emptyMessage", "Aún no hay registros publicados.");

        String template = """
                <section x-data="{ modalOpen: false }"
                         @object-updated.window="modalOpen = false; window.location.reload()"
                         class="space-y-6">
                  {{#if hasObject}}
                  <div class="flex flex-col sm:flex-row sm:items-end sm:justify-between gap-4">
                    <div>
                      <span class="inline-flex items-center px-2.5 py-0.5 rounded-full text-[11px] font-bold uppercase tracking-wider bg-teal-50 text-teal-700 mb-2">{{object.name}}</span>
                      <h2 class="text-2xl sm:text-3xl font-extrabold text-slate-900 tracking-tight">{{#if config.title}}{{config.title}}{{else}}{{object.pluralName}}{{/if}}</h2>
                      {{#if config.subtitle}}
                      <p class="mt-1.5 text-sm text-slate-600">{{config.subtitle}}</p>
                      {{/if}}
                    </div>
                    <div class="flex flex-wrap items-center gap-3">
                      <span class="text-xs font-medium text-slate-400">{{entryCount}} registro(s)</span>
                      {{#if hasCreateWorkflow}}
                      <button type="button"
                              @click="modalOpen = true"
                              hx-get="{{createWorkflowEmbedUrl}}"
                              hx-target="#bt-microapp-modal-body-{{object.code}}"
                              hx-swap="innerHTML"
                              class="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-brand-600 hover:bg-brand-700 text-white text-xs font-semibold shadow-sm transition-colors">
                        {{config.createButtonLabel}}
                      </button>
                      {{/if}}
                    </div>
                  </div>

                  {{#if config.allowSearch}}
                  <form method="get" class="flex items-center gap-2 max-w-md">
                    <input type="search" name="q" value="{{searchQuery}}" placeholder="Buscar en {{object.pluralName}}..."
                           class="flex-1 rounded-xl border border-slate-300 px-3.5 py-2 text-sm focus:border-brand-500 focus:ring-brand-500"/>
                    <button type="submit" class="px-4 py-2 rounded-xl bg-slate-900 hover:bg-slate-800 text-white text-xs font-semibold">Buscar</button>
                  </form>
                  {{/if}}

                  {{#if hasEntries}}
                    {{#if config.isTable}}
                    <div class="bg-white border border-slate-200 rounded-2xl overflow-hidden shadow-xs">
                      <div class="lg:overflow-x-auto">
                        <table class="block lg:table min-w-full lg:divide-y divide-slate-200 text-sm">
                          <thead class="hidden lg:table-header-group bg-slate-50">
                            <tr>
                              {{#each fields}}
                              <th class="px-4 py-3 text-left text-xs font-semibold text-slate-600 uppercase tracking-wider">{{label}}</th>
                              {{/each}}
                              {{#if hasRowAction}}
                              <th class="px-4 py-3 text-right text-xs font-semibold text-slate-600 uppercase tracking-wider">Acciones</th>
                              {{/if}}
                            </tr>
                          </thead>
                          <tbody class="block lg:table-row-group divide-y divide-slate-100">
                            {{#each entries}}
                            <tr class="block lg:table-row px-4 py-3 lg:p-0 hover:bg-slate-50/70 transition-colors">
                              {{#each cells}}
                              <td class="{{#if value}}flex{{else}}hidden{{/if}} lg:table-cell gap-3 py-1 lg:px-4 lg:py-3 text-slate-700 align-top"><span class="lg:hidden w-28 shrink-0 text-xs font-medium text-slate-500">{{label}}</span><span class="min-w-0 break-words">{{value}}</span></td>
                              {{/each}}
                              {{#if _rowActionUrl}}
                              <td class="block lg:table-cell pt-2 lg:px-4 lg:py-3 lg:text-right align-top whitespace-nowrap">
                                <button type="button"
                                        @click="modalOpen = true"
                                        hx-get="{{_rowActionUrl}}"
                                        hx-target="#bt-microapp-modal-body-{{object.code}}"
                                        hx-swap="innerHTML"
                                        class="inline-flex items-center px-3 py-1.5 rounded-lg bg-brand-50 hover:bg-brand-100 text-brand-700 text-xs font-semibold transition-colors">
                                  {{config.rowActionLabel}}
                                </button>
                              </td>
                              {{/if}}
                            </tr>
                            {{/each}}
                          </tbody>
                        </table>
                      </div>
                    </div>
                    {{else}}
                      {{#if config.isList}}
                      <div class="bg-white border border-slate-200 rounded-2xl divide-y divide-slate-100 shadow-xs overflow-hidden">
                        {{#each entries}}
                        <div class="p-4 sm:p-5 hover:bg-slate-50/70 transition-colors flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3">
                          <div class="min-w-0">
                            <h3 class="text-base font-bold text-slate-900 truncate">{{_title}}</h3>
                            {{#if _subtitle}}
                            <p class="text-sm text-slate-600 mt-0.5 line-clamp-2">{{_subtitle}}</p>
                            {{/if}}
                          </div>
                          <div class="flex flex-wrap items-center gap-1.5 shrink-0">
                            {{#each cells}}
                              {{#if hasValue}}
                              <span class="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-slate-100 text-xs text-slate-700">
                                <span class="font-semibold text-slate-500">{{label}}:</span>
                                <span>{{value}}</span>
                              </span>
                              {{/if}}
                            {{/each}}
                            {{#if _rowActionUrl}}
                            <button type="button"
                                    @click="modalOpen = true"
                                    hx-get="{{_rowActionUrl}}"
                                    hx-target="#bt-microapp-modal-body-{{object.code}}"
                                    hx-swap="innerHTML"
                                    class="ml-1 inline-flex items-center px-3 py-1.5 rounded-lg bg-brand-600 hover:bg-brand-700 text-white text-xs font-semibold transition-colors">
                              {{config.rowActionLabel}}
                            </button>
                            {{/if}}
                          </div>
                        </div>
                        {{/each}}
                      </div>
                      {{else}}
                      <div class="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-5">
                        {{#each entries}}
                        <article class="bg-white border border-slate-200/80 rounded-2xl overflow-hidden shadow-xs hover:shadow-md transition-all flex flex-col">
                          {{#if _imageUrl}}
                          <div class="aspect-video bg-slate-100 overflow-hidden">
                            <img src="{{_imageUrl}}" alt="{{_title}}" class="w-full h-full object-cover"/>
                          </div>
                          {{/if}}
                          <div class="p-5 flex-1 flex flex-col space-y-3">
                            <div>
                              <h3 class="text-base font-bold text-slate-900">{{_title}}</h3>
                              {{#if _subtitle}}
                              <p class="text-sm text-slate-600 mt-1 line-clamp-2">{{_subtitle}}</p>
                              {{/if}}
                            </div>
                            <dl class="pt-3 border-t border-slate-100 space-y-1.5 text-xs">
                              {{#each cells}}
                                {{#if hasValue}}
                                <div class="flex items-baseline justify-between gap-3">
                                  <dt class="font-semibold text-slate-500 shrink-0">{{label}}</dt>
                                  <dd class="text-slate-800 text-right truncate">{{value}}</dd>
                                </div>
                                {{/if}}
                              {{/each}}
                            </dl>
                            <div class="pt-3 mt-auto border-t border-slate-100 flex items-center justify-between gap-2">
                              {{#if _detailUrl}}
                              <a href="{{_detailUrl}}" class="inline-flex items-center gap-1 text-xs font-semibold text-brand-600 hover:text-brand-700">
                                Ver detalle →
                              </a>
                              {{/if}}
                              {{#if _rowActionUrl}}
                              <button type="button"
                                      @click="modalOpen = true"
                                      hx-get="{{_rowActionUrl}}"
                                      hx-target="#bt-microapp-modal-body-{{object.code}}"
                                      hx-swap="innerHTML"
                                      class="inline-flex items-center px-3 py-1.5 rounded-lg bg-brand-50 hover:bg-brand-100 text-brand-700 text-xs font-semibold transition-colors">
                                {{config.rowActionLabel}}
                              </button>
                              {{/if}}
                            </div>
                          </div>
                        </article>
                        {{/each}}
                      </div>
                      {{/if}}
                    {{/if}}
                  {{else}}
                  <div class="bg-slate-50 border border-dashed border-slate-200 rounded-2xl p-8 text-center text-sm text-slate-500">
                    {{config.emptyMessage}}
                  </div>
                  {{/if}}

                  {{#if hasPagination}}
                  <nav class="flex items-center justify-center gap-1.5 pt-2" aria-label="Paginación">
                    {{#if pagination.hasPrev}}
                    <a href="{{pagination.prevUrl}}" class="px-3 py-1.5 rounded-lg border border-slate-200 text-xs font-semibold text-slate-700 hover:bg-slate-50">← Anterior</a>
                    {{/if}}
                    {{#each pagination.pages}}
                      {{#if isCurrent}}
                      <span aria-current="page" class="px-3 py-1.5 rounded-lg bg-slate-900 text-white text-xs font-semibold">{{number}}</span>
                      {{else}}
                      <a href="{{url}}" class="px-3 py-1.5 rounded-lg border border-slate-200 text-xs font-semibold text-slate-700 hover:bg-slate-50">{{number}}</a>
                      {{/if}}
                    {{/each}}
                    {{#unless pagination.pages}}
                    <span class="px-3 py-1.5 text-xs text-slate-500">Página {{pagination.page}} de {{pagination.totalPages}}</span>
                    {{/unless}}
                    {{#if pagination.hasNext}}
                    <a href="{{pagination.nextUrl}}" class="px-3 py-1.5 rounded-lg border border-slate-200 text-xs font-semibold text-slate-700 hover:bg-slate-50">Siguiente →</a>
                    {{/if}}
                  </nav>
                  {{/if}}

                  {{#if hasMicroAppModal}}
                  <div x-show="modalOpen" x-cloak
                       class="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/60 backdrop-blur-xs p-4"
                       @keydown.escape.window="modalOpen = false">
                    <div class="bg-white rounded-2xl shadow-2xl border border-slate-200 w-full max-w-2xl max-h-[90vh] overflow-y-auto" @click.away="modalOpen = false">
                      <div class="flex items-center justify-between px-6 py-4 border-b border-slate-100">
                        <h3 class="text-base font-bold text-slate-900">{{object.name}}</h3>
                        <button type="button" @click="modalOpen = false" class="p-1.5 rounded-lg text-slate-400 hover:text-slate-700 hover:bg-slate-100" aria-label="Cerrar">✕</button>
                      </div>
                      <div id="bt-microapp-modal-body-{{object.code}}" class="p-6">
                        <div class="py-8 text-center text-sm text-slate-400">Cargando flujo...</div>
                      </div>
                    </div>
                  </div>
                  {{/if}}
                  {{else}}
                  <div class="bg-teal-50/60 border border-dashed border-teal-300 rounded-2xl p-6 text-center space-y-1.5">
                    <p class="text-sm font-semibold text-teal-900">Listado de Objeto Dinámico</p>
                    <p class="text-xs text-teal-700">Selecciona un Objeto Dinámico publicado en la configuración de este componente desde el Constructor de Páginas.</p>
                  </div>
                  {{/if}}
                </section>
                """;

        return new PageWidgetDefinition(
                "object-list",
                "Listado de Objeto Dinámico",
                "Datos y Objetos",
                "Muestra registros en vivo desde cualquier Objeto Dinámico publicado con búsqueda y acciones de Micro-App conectadas a Flujos de Trabajo.",
                "circle-stack",
                List.of("main", "hero", "sidebar"),
                defaults,
                List.of(
                        ConfigField.objectSelect("objectCode", "Objeto Dinámico publicado", "Selecciona un objeto publicado"),
                        ConfigField.text("title", "Título de sección (opcional)", ""),
                        ConfigField.text("subtitle", "Subtítulo (opcional)", ""),
                        ConfigField.select("layout", "Modo de visualización", List.of("cards", "table", "list")),
                        ConfigField.number("limit", "Registros por página (1-100)", "12"),
                        ConfigField.bool("paginate", "Paginar (lee ?page= de la URL)"),
                        ConfigField.bool("allSites", "Mostrar registros de todos los sitios (objetos por sitio)"),
                        ConfigField.text("siteItemField", "Incluir registros de otros sitios que nombran a este (lista.campo, opcional)", "items.marca"),
                        ConfigField.bool("allowSearch", "Mostrar buscador en vivo"),
                        ConfigField.text("filterField", "Filtrar por campo (opcional)", "estado"),
                        ConfigField.text("filterValue", "Valor del filtro (opcional)", "Activo"),
                        ConfigField.textarea("filters", "Filtros adicionales (JSON opcional)", "[{\"field\":\"marca\",\"value\":\"mi-marca\"},{\"field\":\"categoria\",\"param\":\"categoria\"}]"),
                        ConfigField.text("urlFilterFields", "Campos filtrables desde la URL (separados por coma)", "categoria"),
                        ConfigField.text("sortField", "Ordenar por campo (opcional)", "orden"),
                        ConfigField.select("sortDirection", "Dirección del orden", List.of("desc", "asc")),
                        ConfigField.text("detailPageUrl", "URL página de detalle (opcional)", "/public/mi-sitio/detalle"),
                        ConfigField.text("detailLookupField", "Campo para enlace de detalle (opcional, ej. slug)", "slug"),
                        ConfigField.text("detailLookupParam", "Parámetro URL de detalle (vacío = igual al campo)", ""),
                        ConfigField.workflowSelect("createWorkflowSlug", "Flujo para crear registro (opcional)", "Selecciona un flujo CREATE"),
                        ConfigField.text("createButtonLabel", "Texto botón crear", "+ Nuevo registro"),
                        ConfigField.workflowSelect("rowActionWorkflowSlug", "Flujo de acción por registro (opcional)", "Selecciona un flujo UPDATE"),
                        ConfigField.text("rowActionLabel", "Texto acción por registro", "Gestionar"),
                        ConfigField.text("emptyMessage", "Mensaje sin registros", "Aún no hay registros publicados.")
                ),
                List.of("hasObject", "object.code", "object.name", "object.pluralName", "fields", "fields[].options", "fields[].isRepeatable", "entries", "hasEntries", "entryCount", "pageEntryCount", "filterValues.<campo>", "hasPagination", "pagination.page", "pagination.totalPages", "pagination.prevUrl", "pagination.nextUrl", "pagination.pages", "entries[].<campo>", "entries[].<repetible> (lista: {{#each}})", "entries[]._title", "entries[]._subtitle", "entries[]._imageUrl", "entries[]._detailUrl", "entries[]._rowActionUrl", "entries[].cells", "hasCreateWorkflow", "createWorkflowEmbedUrl", "hasRowAction", "config.title", "config.subtitle", "config.layout", "config.isTable", "config.isCards", "config.isList", "config.emptyMessage"),
                template
        );
    }

    private PageWidgetDefinition objectDetail() {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("objectCode", "");
        defaults.put("entryId", "");
        defaults.put("lookupField", "");
        defaults.put("lookupParam", "");
        defaults.put("backUrl", "");
        defaults.put("backLabel", "← Volver al listado");
        defaults.put("actionWorkflowSlug", "");
        defaults.put("actionButtonLabel", "Editar / Gestionar");
        defaults.put("notFoundMessage", "Selecciona un registro válido (parámetro ?entryId=...) para ver su detalle.");

        String template = """
                <section x-data="{ modalOpen: false }"
                         @object-updated.window="modalOpen = false; window.location.reload()"
                         class="space-y-4">
                  <div class="flex items-center justify-between gap-3">
                    {{#if config.backUrl}}
                    <a href="{{config.backUrl}}" class="inline-flex items-center text-xs font-semibold text-brand-600 hover:underline">{{config.backLabel}}</a>
                    {{else}}
                    <span></span>
                    {{/if}}
                    {{#if hasActionWorkflow}}
                    <button type="button"
                            @click="modalOpen = true"
                            hx-get="{{actionWorkflowEmbedUrl}}"
                            hx-target="#bt-microapp-detail-modal-body"
                            hx-swap="innerHTML"
                            class="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-brand-600 hover:bg-brand-700 text-white text-xs font-semibold shadow-sm transition-colors">
                      {{config.actionButtonLabel}}
                    </button>
                    {{/if}}
                  </div>
                  {{#if hasEntry}}
                  <article class="bg-white border border-slate-200/80 rounded-2xl overflow-hidden shadow-xs">
                    {{#if entry._imageUrl}}
                    <div class="max-h-96 bg-slate-100 overflow-hidden">
                      <img src="{{entry._imageUrl}}" alt="{{entry._title}}" class="w-full h-full object-cover"/>
                    </div>
                    {{/if}}
                    <div class="p-6 sm:p-8 space-y-5">
                      <div>
                        <span class="inline-flex items-center px-2.5 py-0.5 rounded-full text-[11px] font-bold uppercase tracking-wider bg-teal-50 text-teal-700 mb-2">{{object.name}}</span>
                        <h1 class="text-2xl sm:text-3xl font-extrabold text-slate-900 tracking-tight">{{entry._title}}</h1>
                        {{#if entry._subtitle}}
                        <p class="mt-2 text-base text-slate-600">{{entry._subtitle}}</p>
                        {{/if}}
                      </div>
                      <dl class="grid grid-cols-1 sm:grid-cols-2 gap-4 pt-5 border-t border-slate-100">
                        {{#each entry.cells}}
                          {{#if hasValue}}
                          <div class="bg-slate-50/70 rounded-xl p-3.5 border border-slate-100">
                            <dt class="text-[11px] font-bold uppercase tracking-wider text-slate-500">{{label}}</dt>
                            <dd class="mt-1 text-sm text-slate-900 whitespace-pre-line">{{value}}</dd>
                          </div>
                          {{/if}}
                        {{/each}}
                      </dl>
                    </div>
                  </article>
                  {{#if hasActionWorkflow}}
                  <div x-show="modalOpen" x-cloak
                       class="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/60 backdrop-blur-xs p-4"
                       @keydown.escape.window="modalOpen = false">
                    <div class="bg-white rounded-2xl shadow-2xl border border-slate-200 w-full max-w-2xl max-h-[90vh] overflow-y-auto" @click.away="modalOpen = false">
                      <div class="flex items-center justify-between px-6 py-4 border-b border-slate-100">
                        <h3 class="text-base font-bold text-slate-900">{{config.actionButtonLabel}} — {{object.name}}</h3>
                        <button type="button" @click="modalOpen = false" class="p-1.5 rounded-lg text-slate-400 hover:text-slate-700 hover:bg-slate-100" aria-label="Cerrar">✕</button>
                      </div>
                      <div id="bt-microapp-detail-modal-body" class="p-6">
                        <div class="py-8 text-center text-sm text-slate-400">Cargando flujo...</div>
                      </div>
                    </div>
                  </div>
                  {{/if}}
                  {{else}}
                  <div class="bg-slate-50 border border-dashed border-slate-300 rounded-2xl p-8 text-center text-sm text-slate-500">
                    {{config.notFoundMessage}}
                  </div>
                  {{/if}}
                </section>
                """;

        return new PageWidgetDefinition(
                "object-detail",
                "Detalle de Registro de Objeto",
                "Datos y Objetos",
                "Muestra el detalle completo de un registro de Objeto Dinámico (?entryId=<uuid>) y permite disparar un flujo de edición/gestión sobre él.",
                "identification",
                List.of("main", "hero"),
                defaults,
                List.of(
                        ConfigField.objectSelect("objectCode", "Objeto Dinámico publicado", "Selecciona un objeto publicado"),
                        ConfigField.text("lookupField", "Buscar por campo (opcional, ej. slug; vacío = ?entryId=)", "slug"),
                        ConfigField.text("lookupParam", "Parámetro URL de búsqueda (vacío = igual al campo)", ""),
                        ConfigField.text("entryId", "ID fijo del registro (opcional; vacío = lee ?entryId= de la URL)", ""),
                        ConfigField.bool("allSites", "Buscar el registro en todos los sitios (objetos por sitio)"),
                        ConfigField.text("backUrl", "URL botón volver (opcional)", "/public/mi-sitio/listado"),
                        ConfigField.text("backLabel", "Texto botón volver", "← Volver al listado"),
                        ConfigField.workflowSelect("actionWorkflowSlug", "Flujo de acción sobre este registro (opcional)", "Selecciona un flujo UPDATE"),
                        ConfigField.text("actionButtonLabel", "Texto botón de acción", "Editar / Gestionar"),
                        ConfigField.text("notFoundMessage", "Mensaje si no se encuentra", "Registro no encontrado.")
                ),
                List.of("hasObject", "hasEntry", "object.code", "object.name", "object.pluralName", "entry.id", "entry.<campo>", "entry.<repetible> (lista: {{#each}})", "entry._title", "entry._subtitle", "entry._imageUrl", "entry.cells", "hasActionWorkflow", "actionWorkflowEmbedUrl", "config.backUrl", "config.backLabel"),
                template
        );
    }
}
