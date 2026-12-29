package io.blocktics.objects.service;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.objects.domain.ObjectDefinition;
import io.blocktics.objects.domain.ObjectRelationship;
import io.blocktics.objects.repository.ObjectDefinitionRepository;
import io.blocktics.objects.repository.ObjectRelationshipRepository;
import io.blocktics.platform.api.ObjectDataAPI;
import io.blocktics.platform.api.PlatformAPI;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.*;

/**
 * Motor de acceso dinámico a registros sobre las tablas físicas {@code obj_*} en PostgreSQL.
 * Implementa {@link ObjectDataAPI} para ser consumido desde otros módulos/apps (Workflows, CMS).
 * Todas las queries son parametrizadas y filtradas obligatoriamente por {@code instance_id}.
 */
@Service
@Transactional
public class ObjectEntryService implements ObjectDataAPI {

    /** Columnas de sistema por las que también se puede ordenar. */
    private static final Set<String> SORTABLE_SYSTEM_COLUMNS = Set.of("created_at", "updated_at");

    private static final Set<String> SEARCHABLE_TYPES = Set.of("text", "email", "phone", "textarea", "richtext", "select");

    private final ObjectDefinitionRepository definitionRepository;
    private final ObjectRelationshipRepository relationshipRepository;
    private final ObjectSchemaManager schemaManager;
    private final NamedParameterJdbcTemplate jdbc;
    private final PlatformAPI platformAPI;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ObjectEntryService(ObjectDefinitionRepository definitionRepository,
                              ObjectRelationshipRepository relationshipRepository,
                              ObjectSchemaManager schemaManager,
                              NamedParameterJdbcTemplate jdbc,
                              PlatformAPI platformAPI) {
        this.definitionRepository = definitionRepository;
        this.relationshipRepository = relationshipRepository;
        this.schemaManager = schemaManager;
        this.jdbc = jdbc;
        this.platformAPI = platformAPI;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ObjectSummary> listPublishedObjects() {
        UUID instanceId = currentInstanceId();
        return definitionRepository
            .findByInstanceIdAndStatusOrderByNameAsc(instanceId, ObjectDefinition.ObjectStatus.PUBLISHED)
            .stream()
            .map(d -> new ObjectSummary(d.getCode(), d.getName(), d.getPluralName(), d.getTableName(), d.getFields()))
            .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ObjectSummary> findPublishedObject(String objectCode) {
        return findPublishedObject(currentInstanceId(), objectCode);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ObjectSummary> findPublishedObject(UUID instanceId, String objectCode) {
        if (objectCode == null || objectCode.isBlank()) {
            return Optional.empty();
        }
        return definitionRepository.findByInstanceIdAndCode(resolveInstance(instanceId), objectCode)
            .filter(ObjectDefinition::isPublished)
            .map(d -> new ObjectSummary(d.getCode(), d.getName(), d.getPluralName(), d.getTableName(), d.getFields()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Map<String, Object>> findFirstByField(String objectCode, String fieldName, Object value) {
        return findFirstByField(currentInstanceId(), objectCode, fieldName, value);
    }

    /** Igual que {@link #findFirstByField(String, String, Object)} con la instancia explícita. */
    @Override
    @Transactional(readOnly = true)
    public Optional<Map<String, Object>> findFirstByField(UUID requestedInstanceId, String objectCode, String fieldName, Object value) {
        return findFirstByField(requestedInstanceId, null, objectCode, fieldName, value);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Map<String, Object>> findFirstByField(UUID requestedInstanceId, UUID siteId, String objectCode, String fieldName, Object value) {
        if (fieldName == null || fieldName.isBlank() || value == null || value.toString().isBlank()) {
            return Optional.empty();
        }
        UUID instanceId = resolveInstance(requestedInstanceId);
        ObjectDefinition def = requirePublishedObject(instanceId, objectCode);
        String table = schemaManager.requireSafeIdentifier(def.getTableName(), "tableName");
        String col = schemaManager.requireSafeColumnName(fieldName.trim().toLowerCase(Locale.ROOT));

        String fieldType = def.getFields().stream()
            .filter(f -> col.equals(f.get("name")))
            .map(f -> f.get("type") != null ? f.get("type").toString() : "text")
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException(
                "El campo '" + col + "' no existe en el objeto '" + objectCode + "'."));
        Object coerced = coerceValue(fieldType, value, col);

        MapSqlParameterSource params = new MapSqlParameterSource()
            .addValue("instanceId", instanceId)
            .addValue("val", coerced);
        String sql = "SELECT * FROM " + table + " WHERE instance_id = :instanceId AND " + col + " = :val"
            + siteClause(def, siteId, params) + " ORDER BY created_at DESC LIMIT 1";
        List<Map<String, Object>> rows = jdbc.queryForList(sql, params);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listEntries(String objectCode) {
        return searchEntries(objectCode, null, 0, 200).items();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listEntries(UUID instanceId, String objectCode) {
        return queryEntries(instanceId, objectCode, new EntryQuery(null, List.of(), null, false, 0, MAX_PAGE_SIZE)).items();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Map<String, Object>> searchEntries(String objectCode, String query, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        return searchEntries(objectCode, query, 0, safeLimit).items();
    }

    @Transactional(readOnly = true)
    public EntryPage searchEntries(String objectCode, String query, int page, int size) {
        return searchEntries(objectCode, null, query, page, size);
    }

    /** Búsqueda del panel limitada al sitio activo ({@code null} = todos los sitios). */
    @Transactional(readOnly = true)
    public EntryPage searchEntries(String objectCode, UUID siteId, String query, int page, int size) {
        return queryEntries(currentInstanceId(), siteId, objectCode, new EntryQuery(query, List.of(), null, false, page, size));
    }

    /**
     * Consulta paginada con búsqueda, filtros de igualdad y orden, resuelta en SQL.
     * Los nombres de campo de filtros y orden se validan contra la definición del objeto
     * (lista blanca) y contra {@link ObjectSchemaManager#SAFE_IDENTIFIER}; los valores van
     * siempre como parámetros.
     *
     * @throws IllegalArgumentException si un filtro u orden usa un campo que no existe o no es filtrable
     */
    @Override
    @Transactional(readOnly = true)
    public EntryPage queryEntries(UUID requestedInstanceId, String objectCode, EntryQuery query) {
        return queryEntries(requestedInstanceId, null, objectCode, query);
    }

    @Override
    @Transactional(readOnly = true)
    public EntryPage queryEntries(UUID requestedInstanceId, UUID siteId, String objectCode, EntryQuery query) {
        return queryEntries(requestedInstanceId, siteId, objectCode, query, null, null, null, null, null);
    }

    /**
     * Registros del sitio y, además, los de otros sitios cuya lista {@code siteItemField} ({@code lista.campo})
     * tiene algún elemento con {@code siteCode} (sin distinguir mayúsculas). Ver ADR-0057 §15.
     *
     * @throws IllegalArgumentException si {@code siteItemField} no es un campo de una lista del objeto
     */
    @Override
    @Transactional(readOnly = true)
    public EntryPage queryEntries(UUID requestedInstanceId, UUID siteId, String objectCode, EntryQuery query,
                                  String siteItemField, String siteCode) {
        return queryEntries(requestedInstanceId, siteId, objectCode, query, null, null, null, siteItemField, siteCode);
    }

    /**
     * Consulta del panel de gestión: como {@link #queryEntries(UUID, UUID, String, EntryQuery)} y además un
     * rango de fechas sobre {@code dateField} ({@code from}/{@code to} incluidos; {@code null} = abierto),
     * para los filtros rápidos «Hoy», «Mañana», «Próximos 7 días»…
     */
    @Transactional(readOnly = true)
    public EntryPage searchAdmin(String objectCode, UUID siteId, EntryQuery query, String dateField, LocalDate from, LocalDate to) {
        return queryEntries(currentInstanceId(), siteId, objectCode, query, dateField, from, to, null, null);
    }

    private EntryPage queryEntries(UUID requestedInstanceId, UUID siteId, String objectCode, EntryQuery query,
                                   String dateField, LocalDate from, LocalDate to,
                                   String siteItemField, String siteCode) {
        UUID instanceId = resolveInstance(requestedInstanceId);
        EntryQuery q = query != null ? query : new EntryQuery(null, List.of(), null, false, 0, 12);
        ObjectDefinition def = requirePublishedObject(instanceId, objectCode);
        String table = schemaManager.requireSafeIdentifier(def.getTableName(), "tableName");
        Map<String, String> typesByField = fieldTypes(def);

        StringBuilder where = new StringBuilder(" WHERE instance_id = :instanceId");
        MapSqlParameterSource params = new MapSqlParameterSource();
        params.addValue("instanceId", instanceId);
        boolean crossSite = siteId != null && def.isSiteScoped() && siteItemField != null && !siteItemField.isBlank()
            && siteCode != null && !siteCode.isBlank();
        if (crossSite) {
            String[] path = siteItemPath(def, siteItemField);
            String list = schemaManager.requireSafeColumnName(path[0]);
            params.addValue("siteId", siteId);
            params.addValue("itemSiteField", path[1]);
            params.addValue("itemSiteCode", siteCode.trim());
            where.append(" AND (site_id = :siteId OR EXISTS (SELECT 1 FROM jsonb_array_elements(CASE WHEN jsonb_typeof(CAST(")
                .append(list).append(" AS jsonb)) = 'array' THEN CAST(").append(list)
                .append(" AS jsonb) ELSE '[]'::jsonb END) AS it(el) WHERE LOWER(it.el ->> :itemSiteField) = LOWER(:itemSiteCode)))");
        } else {
            where.append(siteClause(def, siteId, params));
        }

        String search = q.search();
        if (search != null && !search.isBlank()) {
            List<String> clauses = new ArrayList<>();
            for (Map.Entry<String, String> f : typesByField.entrySet()) {
                if (SEARCHABLE_TYPES.contains(f.getValue())) {
                    String col = schemaManager.requireSafeColumnName(f.getKey());
                    clauses.add("COALESCE(CAST(" + col + " AS TEXT), '') ILIKE :q");
                }
            }
            if (!clauses.isEmpty()) {
                where.append(" AND (").append(String.join(" OR ", clauses)).append(")");
                params.addValue("q", "%" + search.trim() + "%");
            }
        }

        int idx = 0;
        for (EntryFilter filter : q.filters()) {
            if (filter == null || filter.field() == null || filter.field().isBlank()
                    || filter.value() == null || filter.value().isBlank()) {
                continue;
            }
            String col = schemaManager.requireSafeColumnName(filter.field().trim().toLowerCase(Locale.ROOT));
            String type = typesByField.get(col);
            if (type == null) {
                throw new IllegalArgumentException("El campo de filtro '" + col + "' no existe en el objeto '" + objectCode + "'.");
            }
            String param = "f" + (idx++);
            String value = filter.value().trim();
            switch (type) {
                case "repeatable" -> throw new IllegalArgumentException("El campo '" + col + "' es repetible y no se puede usar como filtro.");
                case "number" -> {
                    try {
                        params.addValue(param, new BigDecimal(value));
                        where.append(" AND ").append(col).append(" = :").append(param);
                    } catch (NumberFormatException e) {
                        where.append(" AND FALSE");
                    }
                }
                case "boolean" -> {
                    params.addValue(param, "true".equalsIgnoreCase(value) || "1".equals(value) || "on".equalsIgnoreCase(value));
                    where.append(" AND COALESCE(").append(col).append(", FALSE) = :").append(param);
                }
                case "date" -> {
                    try {
                        params.addValue(param, Date.valueOf(LocalDate.parse(value)));
                        where.append(" AND ").append(col).append(" = :").append(param);
                    } catch (Exception e) {
                        where.append(" AND FALSE");
                    }
                }
                default -> {
                    params.addValue(param, value);
                    where.append(" AND LOWER(TRIM(CAST(").append(col).append(" AS TEXT))) = LOWER(:").append(param).append(")");
                }
            }
        }

        if (dateField != null && !dateField.isBlank() && (from != null || to != null)) {
            String col = schemaManager.requireSafeColumnName(dateField.trim().toLowerCase(Locale.ROOT));
            if (!"date".equals(typesByField.get(col))) {
                throw new IllegalArgumentException("El campo '" + col + "' no es una fecha del objeto '" + objectCode + "'.");
            }
            if (from != null) {
                where.append(" AND ").append(col).append(" >= :dateFrom");
                params.addValue("dateFrom", Date.valueOf(from));
            }
            if (to != null) {
                where.append(" AND ").append(col).append(" <= :dateTo");
                params.addValue("dateTo", Date.valueOf(to));
            }
        }

        String orderBy = buildOrderBy(q, typesByField, objectCode);

        int safePage = q.page();
        int safeSize = q.size();
        Long totalObj = jdbc.queryForObject("SELECT COUNT(*) FROM " + table + where, params, Long.class);
        long total = totalObj != null ? totalObj : 0L;
        int totalPages = (int) Math.max(1, Math.ceil((double) total / safeSize));

        params.addValue("limit", safeSize);
        params.addValue("offset", (long) safePage * safeSize);
        String sql = "SELECT * FROM " + table + where + orderBy + " LIMIT :limit OFFSET :offset";
        List<Map<String, Object>> items = jdbc.queryForList(sql, params);

        return new EntryPage(items, total, safePage, safeSize, totalPages);
    }

    private String buildOrderBy(EntryQuery q, Map<String, String> typesByField, String objectCode) {
        String sortField = q.sortField() != null ? q.sortField().trim().toLowerCase(Locale.ROOT) : "";
        if (sortField.isEmpty()) {
            return " ORDER BY created_at DESC, id";
        }
        String col;
        if (SORTABLE_SYSTEM_COLUMNS.contains(sortField)) {
            col = sortField;
        } else {
            col = schemaManager.requireSafeColumnName(sortField);
            String type = typesByField.get(col);
            if (type == null) {
                throw new IllegalArgumentException("El campo de orden '" + col + "' no existe en el objeto '" + objectCode + "'.");
            }
            if ("repeatable".equals(type)) {
                throw new IllegalArgumentException("El campo '" + col + "' es repetible y no se puede usar para ordenar.");
            }
        }
        String dir = q.sortAscending() ? "ASC" : "DESC";
        return " ORDER BY " + col + " " + dir + " NULLS LAST, created_at DESC, id";
    }

    /** Valida {@code lista.campo} contra la definición: {@code [lista, campo]}. */
    private static String[] siteItemPath(ObjectDefinition def, String siteItemField) {
        String raw = siteItemField.trim().toLowerCase(Locale.ROOT);
        int dot = raw.indexOf('.');
        if (dot <= 0 || dot == raw.length() - 1 || raw.indexOf('.', dot + 1) >= 0) {
            throw new IllegalArgumentException("El campo de sitio '" + raw + "' debe tener la forma lista.campo.");
        }
        String list = raw.substring(0, dot);
        String sub = raw.substring(dot + 1);
        if (def.getFields() != null) {
            for (Map<String, Object> field : def.getFields()) {
                if (!list.equals(String.valueOf(field.get("name")))) continue;
                if (!"repeatable".equalsIgnoreCase(String.valueOf(field.get("type")))) break;
                if (field.get("fields") instanceof List<?> subs) {
                    for (Object o : subs) {
                        if (o instanceof Map<?, ?> m && sub.equals(String.valueOf(m.get("name")))) {
                            return new String[] {list, sub};
                        }
                    }
                }
            }
        }
        throw new IllegalArgumentException("El campo de sitio '" + raw + "' no es un campo de una lista del objeto.");
    }

    private Map<String, String> fieldTypes(ObjectDefinition def) {
        Map<String, String> types = new LinkedHashMap<>();
        if (def.getFields() != null) {
            for (Map<String, Object> field : def.getFields()) {
                if (field.get("name") == null) continue;
                String type = field.get("type") != null ? field.get("type").toString().toLowerCase(Locale.ROOT) : "text";
                types.put(field.get("name").toString(), type);
            }
        }
        return types;
    }

    /** Cantidad de registros del objeto en la instancia. */
    @Transactional(readOnly = true)
    public long countEntries(UUID instanceId, String objectCode) {
        ObjectDefinition def = requirePublishedObject(instanceId, objectCode);
        String table = schemaManager.requireSafeIdentifier(def.getTableName(), "tableName");
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE instance_id = :instanceId",
            Map.of("instanceId", instanceId), Long.class);
        return count != null ? count : 0L;
    }

    @Transactional(readOnly = true)
    public Set<UUID> getManyToManyTargetIds(UUID relationshipId, UUID sourceEntryId) {
        if (relationshipId == null || sourceEntryId == null) {
            return Set.of();
        }
        UUID instanceId = currentInstanceId();
        ObjectRelationship rel = relationshipRepository.findByIdAndInstanceId(relationshipId, instanceId).orElse(null);
        if (rel == null || rel.getRelationshipType() != ObjectRelationship.RelationshipType.MANY_TO_MANY
                || !Boolean.TRUE.equals(rel.getAppliedToDb()) || rel.getJoinTableName() == null) {
            return Set.of();
        }
        String joinTable = schemaManager.requireSafeIdentifier(rel.getJoinTableName(), "joinTableName");
        List<UUID> ids = jdbc.queryForList(
            "SELECT target_id FROM " + joinTable + " WHERE source_id = :sourceId",
            Map.of("sourceId", sourceEntryId),
            UUID.class
        );
        return new LinkedHashSet<>(ids);
    }

    public void syncManyToMany(UUID relationshipId, UUID sourceEntryId, Collection<UUID> targetIds) {
        if (relationshipId == null || sourceEntryId == null) {
            return;
        }
        UUID instanceId = currentInstanceId();
        ObjectRelationship rel = relationshipRepository.findByIdAndInstanceId(relationshipId, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Relación no encontrada."));
        if (rel.getRelationshipType() != ObjectRelationship.RelationshipType.MANY_TO_MANY
                || !Boolean.TRUE.equals(rel.getAppliedToDb()) || rel.getJoinTableName() == null) {
            return;
        }
        ObjectDefinition sourceDef = definitionRepository.findByIdAndInstanceId(rel.getSourceObjectId(), instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Objeto origen no encontrado."));
        ObjectDefinition targetDef = definitionRepository.findByIdAndInstanceId(rel.getTargetObjectId(), instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Objeto destino no encontrado."));

        String sourceTable = schemaManager.requireSafeIdentifier(sourceDef.getTableName(), "sourceTable");
        String targetTable = schemaManager.requireSafeIdentifier(targetDef.getTableName(), "targetTable");
        String joinTable = schemaManager.requireSafeIdentifier(rel.getJoinTableName(), "joinTableName");

        // Verify source entry belongs to current tenant
        Integer exists = jdbc.queryForObject(
            "SELECT COUNT(*) FROM " + sourceTable + " WHERE id = :id AND instance_id = :instanceId",
            Map.of("id", sourceEntryId, "instanceId", instanceId),
            Integer.class
        );
        if (exists == null || exists == 0) {
            throw new IllegalArgumentException("Registro origen no pertenece al tenant actual.");
        }

        jdbc.update("DELETE FROM " + joinTable + " WHERE source_id = :sourceId", Map.of("sourceId", sourceEntryId));

        if (targetIds != null) {
            String insertSql = "INSERT INTO " + joinTable + " (source_id, target_id) "
                + "SELECT :sourceId, id FROM " + targetTable + " WHERE id = :targetId AND instance_id = :instanceId "
                + "ON CONFLICT DO NOTHING";
            for (UUID targetId : new LinkedHashSet<>(targetIds)) {
                if (targetId == null) continue;
                jdbc.update(insertSql, Map.of("sourceId", sourceEntryId, "targetId", targetId, "instanceId", instanceId));
            }
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Map<String, Object>> getEntry(String objectCode, UUID entryId) {
        return getEntry(currentInstanceId(), objectCode, entryId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Map<String, Object>> getEntry(UUID requestedInstanceId, String objectCode, UUID entryId) {
        return getEntry(requestedInstanceId, null, objectCode, entryId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Map<String, Object>> getEntry(UUID requestedInstanceId, UUID siteId, String objectCode, UUID entryId) {
        if (entryId == null) {
            return Optional.empty();
        }
        UUID instanceId = resolveInstance(requestedInstanceId);
        ObjectDefinition def = requirePublishedObject(instanceId, objectCode);
        String table = schemaManager.requireSafeIdentifier(def.getTableName(), "tableName");

        MapSqlParameterSource params = new MapSqlParameterSource()
            .addValue("id", entryId)
            .addValue("instanceId", instanceId);
        String sql = "SELECT * FROM " + table + " WHERE id = :id AND instance_id = :instanceId" + siteClause(def, siteId, params);
        List<Map<String, Object>> rows = jdbc.queryForList(sql, params);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public Map<String, Object> createEntry(String objectCode, Map<String, Object> values) {
        return createEntry(currentInstanceId(), null, currentUserId(), objectCode, values);
    }

    /** Crea con la instancia explícita; el autor es el usuario autenticado si lo hay (visitante anónimo: {@code null}). */
    @Override
    public Map<String, Object> createEntry(UUID instanceId, String objectCode, Map<String, Object> values) {
        return createEntry(resolveInstance(instanceId), null, currentUserId(), objectCode, values);
    }

    /** Crea en el sitio indicado; el autor es el usuario autenticado si lo hay. */
    @Override
    public Map<String, Object> createEntry(UUID instanceId, UUID siteId, String objectCode, Map<String, Object> values) {
        return createEntry(resolveInstance(instanceId), siteId, currentUserId(), objectCode, values);
    }

    /**
     * Crea un registro con la instancia (y opcionalmente el sitio y el usuario) explícitos,
     * para aprovisionamiento declarativo sin usuario autenticado.
     */
    public Map<String, Object> createEntry(UUID instanceId, UUID siteId, UUID userId, String objectCode, Map<String, Object> values) {
        ObjectDefinition def = requirePublishedObject(instanceId, objectCode);
        String table = schemaManager.requireSafeIdentifier(def.getTableName(), "tableName");

        UUID newId = UUID.randomUUID();
        List<String> cols = new ArrayList<>(List.of("id", "instance_id", "created_by", "updated_by"));
        List<String> placeholders = new ArrayList<>(List.of(":id", ":instance_id", ":created_by", ":updated_by"));

        MapSqlParameterSource params = new MapSqlParameterSource();
        params.addValue("id", newId);
        params.addValue("instance_id", instanceId);
        params.addValue("created_by", userId);
        params.addValue("updated_by", userId);
        if (siteId != null) {
            cols.add("site_id");
            placeholders.add(":site_id");
            params.addValue("site_id", siteId);
        }

        Map<String, Object> safeValues = values != null ? values : Collections.emptyMap();
        bindFieldValues(def, safeValues, cols, placeholders, params, false);
        bindIncomingFkValues(instanceId, def, safeValues, cols, placeholders, params, false);

        String sql = "INSERT INTO " + table + " (" + String.join(", ", cols) + ") VALUES (" + String.join(", ", placeholders) + ")";
        jdbc.update(sql, params);

        return getEntry(instanceId, objectCode, newId).orElse(Map.of("id", newId));
    }

    @Override
    public Optional<Map<String, Object>> updateEntry(String objectCode, UUID entryId, Map<String, Object> values) {
        return updateEntry(currentInstanceId(), objectCode, entryId, values);
    }

    @Override
    public Optional<Map<String, Object>> updateEntry(UUID requestedInstanceId, String objectCode, UUID entryId, Map<String, Object> values) {
        UUID instanceId = resolveInstance(requestedInstanceId);
        UUID userId = currentUserId();
        ObjectDefinition def = requirePublishedObject(instanceId, objectCode);
        String table = schemaManager.requireSafeIdentifier(def.getTableName(), "tableName");

        if (getEntry(instanceId, objectCode, entryId).isEmpty()) {
            return Optional.empty();
        }

        List<String> assignments = new ArrayList<>(List.of("updated_at = NOW()", "updated_by = :updated_by"));
        MapSqlParameterSource params = new MapSqlParameterSource();
        params.addValue("id", entryId);
        params.addValue("instance_id", instanceId);
        params.addValue("updated_by", userId);

        Map<String, Object> safeValues = values != null ? values : Collections.emptyMap();
        bindFieldValues(def, safeValues, assignments, null, params, true);
        bindIncomingFkValues(instanceId, def, safeValues, assignments, null, params, true);

        String sql = "UPDATE " + table + " SET " + String.join(", ", assignments) + " WHERE id = :id AND instance_id = :instance_id";
        jdbc.update(sql, params);

        return getEntry(instanceId, objectCode, entryId);
    }

    @Override
    public boolean deleteEntry(String objectCode, UUID entryId) {
        UUID instanceId = currentInstanceId();
        ObjectDefinition def = requirePublishedObject(instanceId, objectCode);
        String table = schemaManager.requireSafeIdentifier(def.getTableName(), "tableName");

        int affected = jdbc.update(
            "DELETE FROM " + table + " WHERE id = :id AND instance_id = :instanceId",
            Map.of("id", entryId, "instanceId", instanceId)
        );
        return affected > 0;
    }

    private void bindFieldValues(ObjectDefinition def,
                                 Map<String, Object> values,
                                 List<String> colsOrAssignments,
                                 List<String> placeholders,
                                 MapSqlParameterSource params,
                                 boolean isUpdate) {
        for (Map<String, Object> field : def.getFields()) {
            String col = schemaManager.requireSafeColumnName(field.get("name").toString());
            if (isUpdate && !values.containsKey(col)) {
                continue;
            }
            String type = field.get("type") != null ? field.get("type").toString() : "text";
            boolean required = Boolean.TRUE.equals(field.get("required"));
            Object raw = values.get(col);

            if (required && !"boolean".equals(type) && (raw == null || raw.toString().isBlank())) {
                throw new IllegalArgumentException("El campo obligatorio '" + field.get("label") + "' no puede estar vacío.");
            }

            Object coerced = coerceValue(type, raw, field.get("label") != null ? field.get("label").toString() : col);
            String paramPlaceholder = "repeatable".equals(type) ? "CAST(:" + col + " AS jsonb)" : ":" + col;

            if (isUpdate) {
                colsOrAssignments.add(col + " = " + paramPlaceholder);
            } else {
                colsOrAssignments.add(col);
                placeholders.add(paramPlaceholder);
            }
            params.addValue(col, coerced);
        }
    }

    private void bindIncomingFkValues(UUID instanceId,
                                      ObjectDefinition def,
                                      Map<String, Object> values,
                                      List<String> colsOrAssignments,
                                      List<String> placeholders,
                                      MapSqlParameterSource params,
                                      boolean isUpdate) {
        List<ObjectRelationship> incoming = relationshipRepository.findByInstanceIdAndTargetObjectIdOrderByLabelAsc(instanceId, def.getId());
        for (ObjectRelationship rel : incoming) {
            if (rel.getRelationshipType() == ObjectRelationship.RelationshipType.ONE_TO_MANY
                    && Boolean.TRUE.equals(rel.getAppliedToDb())
                    && rel.getFkColumnName() != null) {
                String fkCol = schemaManager.requireSafeIdentifier(rel.getFkColumnName(), "fkColumnName");
                if (isUpdate && !values.containsKey(fkCol)) {
                    continue;
                }
                Object raw = values.get(fkCol);
                UUID fkUuid = null;
                if (raw != null && !raw.toString().isBlank()) {
                    fkUuid = UUID.fromString(raw.toString().trim());
                }
                if (isUpdate) {
                    colsOrAssignments.add(fkCol + " = :" + fkCol);
                } else {
                    colsOrAssignments.add(fkCol);
                    placeholders.add(":" + fkCol);
                }
                params.addValue(fkCol, fkUuid);
            }
        }
    }

    private Object coerceValue(String type, Object raw, String label) {
        if ("boolean".equals(type)) {
            if (raw instanceof Boolean b) return b;
            return raw != null && ("true".equalsIgnoreCase(raw.toString()) || "on".equalsIgnoreCase(raw.toString()) || "1".equals(raw.toString()));
        }
        if ("repeatable".equals(type)) {
            if (raw == null || raw.toString().isBlank()) return "[]";
            if (raw instanceof String s) return s;
            try {
                return objectMapper.writeValueAsString(raw);
            } catch (Exception e) {
                return "[]";
            }
        }
        if (raw == null || raw.toString().isBlank()) {
            return null;
        }
        String str = raw.toString().trim();
        return switch (type) {
            case "number" -> {
                try {
                    yield new BigDecimal(str);
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("El campo '" + label + "' debe ser numérico.");
                }
            }
            case "date" -> {
                try {
                    yield Date.valueOf(LocalDate.parse(str));
                } catch (Exception e) {
                    throw new IllegalArgumentException("El campo '" + label + "' debe tener formato fecha YYYY-MM-DD.");
                }
            }
            default -> str;
        };
    }

    /** Cambia el sitio de un registro ({@code null} = sin sitio). {@code false} si no existe. */
    public boolean assignSite(String objectCode, UUID entryId, UUID siteId) {
        UUID instanceId = currentInstanceId();
        ObjectDefinition def = requirePublishedObject(instanceId, objectCode);
        String table = schemaManager.requireSafeIdentifier(def.getTableName(), "tableName");
        MapSqlParameterSource params = new MapSqlParameterSource()
            .addValue("id", entryId)
            .addValue("instanceId", instanceId)
            .addValue("siteId", siteId);
        return jdbc.update("UPDATE " + table + " SET site_id = :siteId, updated_at = NOW() WHERE id = :id AND instance_id = :instanceId", params) > 0;
    }

    /** {@code true} si el objeto publicado guarda sus registros por sitio. */
    @Transactional(readOnly = true)
    public boolean isSiteScoped(String objectCode) {
        return requirePublishedObject(currentInstanceId(), objectCode).isSiteScoped();
    }

    /**
     * Condición SQL por sitio: solo para objetos «por sitio» y con un sitio concreto; en la vista global
     * ({@code siteId == null}) o en objetos de toda la instancia no filtra.
     */
    private static String siteClause(ObjectDefinition def, UUID siteId, MapSqlParameterSource params) {
        if (siteId == null || !def.isSiteScoped()) {
            return "";
        }
        params.addValue("siteId", siteId);
        return " AND site_id = :siteId";
    }

    private ObjectDefinition requirePublishedObject(UUID instanceId, String objectCode) {
        ObjectDefinition def = definitionRepository.findByInstanceIdAndCode(instanceId, objectCode)
            .orElseThrow(() -> new IllegalArgumentException("Objeto dinámico no encontrado: " + objectCode));
        if (!def.isPublished()) {
            throw new IllegalStateException("El objeto '" + def.getName() + "' aún está en borrador. Publícalo primero para crear su tabla en BD.");
        }
        return def;
    }

    /** Instancia explícita o, si no se indicó, la del usuario autenticado. */
    private UUID resolveInstance(UUID requested) {
        return requested != null ? requested : currentInstanceId();
    }

    private UUID currentInstanceId() {
        return platformAPI.currentTenant().instanceId();
    }

    private UUID currentUserId() {
        try {
            return platformAPI.currentUser().id();
        } catch (Exception e) {
            return null;
        }
    }
}
