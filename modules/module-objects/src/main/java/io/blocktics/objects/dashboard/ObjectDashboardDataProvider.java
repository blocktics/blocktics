package io.blocktics.objects.dashboard;

import io.blocktics.objects.domain.ObjectDefinition;
import io.blocktics.objects.repository.ObjectDefinitionRepository;
import io.blocktics.objects.service.ObjectSchemaManager;
import io.blocktics.objects.view.AdminView;
import io.blocktics.platform.api.DashboardDataProvider;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Fuentes {@code object:<código>}: los Objetos Dinámicos publicados de la instancia.
 *
 * <p>Los campos de una lista repetible se publican como {@code lista.campo} ({@code items.nombre},
 * {@code items.cantidad}). Un bloque que los usa cuenta o suma por elemento de la lista: «productos más pedidos». El
 * filtro {@code lista.campo = @sitio} deja solo los elementos de ese sitio (su campo guarda el código del sitio) y, en
 * ese caso, no filtra el registro por su sitio: un pedido del portal con productos de varias marcas cuenta para cada
 * marca. Fuera de un sitio, {@code @sitio} no filtra.</p>
 */
@Component
public class ObjectDashboardDataProvider implements DashboardDataProvider {

    /** Campo virtual: fecha de creación del registro. */
    public static final String CREATED_AT = "created_at";
    /** Valor de filtro que significa «el código del sitio del tablero». */
    public static final String SITE_PLACEHOLDER = "@sitio";
    private static final String ITEM = "bt_item";

    private org.springframework.beans.factory.ObjectProvider<io.blocktics.platform.api.SiteContextProvider> sites;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setSites(org.springframework.beans.factory.ObjectProvider<io.blocktics.platform.api.SiteContextProvider> sites) {
        this.sites = sites;
    }

    private final ObjectDefinitionRepository definitionRepository;
    private final ObjectSchemaManager schemaManager;
    private final NamedParameterJdbcTemplate jdbc;

    public ObjectDashboardDataProvider(ObjectDefinitionRepository definitionRepository, ObjectSchemaManager schemaManager,
                                       NamedParameterJdbcTemplate jdbc) {
        this.definitionRepository = definitionRepository;
        this.schemaManager = schemaManager;
        this.jdbc = jdbc;
    }

    @Override
    public String sourceType() {
        return "object";
    }

    @Override
    public List<SourceInfo> listSources(UUID instanceId) {
        return definitionRepository.findByInstanceIdAndStatusOrderByNameAsc(instanceId, ObjectDefinition.ObjectStatus.PUBLISHED)
            .stream().map(ObjectDashboardDataProvider::info).toList();
    }

    static SourceInfo info(ObjectDefinition def) {
        List<SourceField> fields = new ArrayList<>();
        String firstText = null;
        for (Map<String, Object> f : def.getFields()) {
            if (f.get("name") == null) continue;
            String name = f.get("name").toString();
            String type = f.get("type") != null ? f.get("type").toString() : "text";
            List<String> options = f.get("options") instanceof List<?> l ? l.stream().map(String::valueOf).toList() : List.of();
            String label = f.get("label") != null ? f.get("label").toString() : name;
            fields.add(new SourceField(name, label, type, options));
            if (firstText == null && "text".equals(type)) firstText = name;
            if ("repeatable".equals(type) && f.get("fields") instanceof List<?> subs) {
                for (Object o : subs) {
                    if (!(o instanceof Map<?, ?> sub) || sub.get("name") == null) continue;
                    String subName = sub.get("name").toString();
                    String subType = sub.get("type") != null ? sub.get("type").toString() : "text";
                    if (!List.of("text", "number", "select", "boolean").contains(subType)) continue;
                    String subLabel = sub.get("label") != null ? sub.get("label").toString() : subName;
                    List<String> subOptions = sub.get("options") instanceof List<?> l2 ? l2.stream().map(String::valueOf).toList() : List.of();
                    fields.add(new SourceField(name + "." + subName, label + " › " + subLabel, subType, subOptions));
                }
            }
        }
        fields.add(new SourceField(CREATED_AT, "Fecha de creación", "date", List.of()));
        AdminView view = AdminView.of(def.getAdminView());
        String title = !view.titleField().isEmpty() ? view.titleField() : firstText;
        return new SourceInfo(def.getCode(), def.getPluralName() != null ? def.getPluralName() : def.getName(),
            def.isSiteScoped(), fields, title, new LinkedHashMap<>(view.labels()));
    }

    @Override
    public List<Bucket> aggregate(UUID instanceId, UUID siteId, AggregateQuery q) {
        Query query = query(instanceId, siteId, q);
        return SqlAggregation.aggregate(jdbc, query.fromWhere, query.params, withoutSitePlaceholder(q), query::column, query::date,
            query.def.isSiteScoped() ? "site_id" : null);
    }

    @Override
    public List<Map<String, Object>> records(UUID instanceId, UUID siteId, AggregateQuery q, String sortField, boolean ascending) {
        Query query = query(instanceId, siteId, q);
        StringBuilder where = new StringBuilder(query.fromWhere);
        SqlAggregation.appendFilters(where, query.params, withoutSitePlaceholder(q), query::column, query::date);
        String sort = sortField != null && query.column(sortField) != null ? query.column(sortField) : "created_at";
        query.params.addValue("lim", q.limit());
        return jdbc.queryForList("SELECT * " + where + " ORDER BY " + sort + (ascending ? " ASC" : " DESC")
            + " NULLS LAST, created_at DESC LIMIT :lim", query.params);
    }

    private Query query(UUID instanceId, UUID siteId, AggregateQuery q) {
        ObjectDefinition def = definitionRepository.findByInstanceIdAndCode(instanceId, q.sourceCode())
            .filter(ObjectDefinition::isPublished)
            .orElseThrow(() -> new IllegalArgumentException("El objeto «" + q.sourceCode() + "» no existe o no está publicado."));
        String table = schemaManager.requireSafeIdentifier(def.getTableName(), "tableName");
        MapSqlParameterSource params = new MapSqlParameterSource();
        params.addValue("instanceId", instanceId);
        params.addValue("tz", SqlAggregation.zone(q.zone()));
        Map<String, String> types = new LinkedHashMap<>();
        Map<String, Map<String, String>> subTypes = new LinkedHashMap<>();
        for (Map<String, Object> f : def.getFields()) {
            if (f.get("name") == null) continue;
            String name = f.get("name").toString();
            String type = f.get("type") != null ? f.get("type").toString() : "text";
            types.put(name, type);
            if ("repeatable".equals(type) && f.get("fields") instanceof List<?> subs) {
                Map<String, String> st = new LinkedHashMap<>();
                for (Object o : subs) {
                    if (o instanceof Map<?, ?> sub && sub.get("name") != null) {
                        st.put(sub.get("name").toString(), sub.get("type") != null ? sub.get("type").toString() : "text");
                    }
                }
                subTypes.put(name, st);
            }
        }

        // ¿El bloque usa campos de una lista? Solo una lista por bloque.
        String list = null;
        List<String> used = new ArrayList<>();
        used.add(q.groupBy());
        used.add(q.metricField());
        for (Filter f : q.filters()) used.add(f.field());
        for (String u : used) {
            if (u == null || !u.contains(".")) continue;
            String parent = u.substring(0, u.indexOf('.'));
            if (!subTypes.containsKey(parent) || !subTypes.get(parent).containsKey(u.substring(u.indexOf('.') + 1))) {
                throw new IllegalArgumentException("Campo no válido: «" + u + "».");
            }
            if (list != null && !list.equals(parent)) throw new IllegalArgumentException("Un bloque solo puede usar campos de una lista.");
            list = parent;
        }

        // Filtro «lista.campo = @sitio»: los elementos de este sitio, sin filtrar el registro por su sitio.
        String siteItemField = null;
        for (Filter f : q.filters()) {
            if (f.field() != null && f.field().contains(".") && SITE_PLACEHOLDER.equalsIgnoreCase(f.value() == null ? "" : f.value().trim())) {
                siteItemField = f.field();
            }
        }

        StringBuilder fw = new StringBuilder("FROM " + table);
        if (list != null) {
            fw.append(" CROSS JOIN LATERAL jsonb_array_elements(CASE WHEN jsonb_typeof(CAST(")
              .append(schemaManager.requireSafeColumnName(list))
              .append(" AS jsonb)) = 'array' THEN CAST(").append(schemaManager.requireSafeColumnName(list))
              .append(" AS jsonb) ELSE '[]'::jsonb END) AS ").append(ITEM).append('(').append(ITEM).append(')');
        }
        fw.append(" WHERE instance_id = :instanceId");
        if (def.isSiteScoped() && siteId != null && siteItemField == null) {
            fw.append(" AND site_id = :siteId");
            params.addValue("siteId", siteId);
        }
        if (siteItemField != null && siteId != null) {
            String code = siteCode(instanceId, siteId);
            if (code == null) throw new IllegalArgumentException("No se encontró el sitio del tablero.");
            fw.append(" AND LOWER(").append(itemExpr(siteItemField, "text")).append(") = LOWER(:itemSite)");
            params.addValue("itemSite", code);
        }
        return new Query(def, fw.toString(), params, types, subTypes, schemaManager);
    }

    /** Las consultas ignoran el filtro «@sitio» (ya aplicado en el FROM o sin sitio). */
    static AggregateQuery withoutSitePlaceholder(AggregateQuery q) {
        List<Filter> kept = q.filters().stream()
            .filter(f -> !SITE_PLACEHOLDER.equalsIgnoreCase(f.value() == null ? "" : f.value().trim())).toList();
        if (kept.size() == q.filters().size()) return q;
        return new AggregateQuery(q.sourceCode(), q.metric(), q.metricField(), q.groupBy(), kept, q.dateField(),
            q.from(), q.to(), q.limit(), q.zone());
    }

    private String siteCode(UUID instanceId, UUID siteId) {
        io.blocktics.platform.api.SiteContextProvider p = sites != null ? sites.getIfAvailable() : null;
        if (p == null) return null;
        return p.findSitesForInstance(instanceId).stream().filter(s -> siteId.equals(s.id()))
            .map(io.blocktics.platform.api.SiteSummary::code).findFirst().orElse(null);
    }

    /** Expresión SQL de un campo de la lista: texto o número. El nombre viene validado contra la definición. */
    static String itemExpr(String path, String type) {
        String sub = path.substring(path.indexOf('.') + 1);
        if (!sub.matches("[a-zA-Z_][a-zA-Z0-9_]{0,62}")) throw new IllegalArgumentException("Campo no válido: «" + path + "».");
        String text = ITEM + " ->> '" + sub + "'";
        return "number".equals(type) ? "CAST(NULLIF(TRIM(" + text + "), '') AS NUMERIC)" : text;
    }

    private record Query(ObjectDefinition def, String fromWhere, MapSqlParameterSource params,
                         Map<String, String> types, Map<String, Map<String, String>> subTypes, ObjectSchemaManager schemaManager) {
        String column(String field) {
            if (CREATED_AT.equals(field)) return "created_at";
            if (field != null && field.contains(".")) {
                String parent = field.substring(0, field.indexOf('.'));
                String sub = field.substring(field.indexOf('.') + 1);
                Map<String, String> st = subTypes.get(parent);
                if (st == null || !st.containsKey(sub)) return null;
                return itemExpr(field, st.get(sub));
            }
            if (field == null || !types.containsKey(field) || "repeatable".equals(types.get(field))) return null;
            return schemaManager.requireSafeColumnName(field);
        }

        String date(String field) {
            if (CREATED_AT.equals(field)) return "(created_at AT TIME ZONE :tz)::date";
            if (field == null || !"date".equals(types.get(field))) return null;
            return "CAST(" + schemaManager.requireSafeColumnName(field) + " AS DATE)";
        }
    }
}
