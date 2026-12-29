package io.blocktics.objects.backup;

import io.blocktics.objects.domain.ObjectDefinition;
import io.blocktics.objects.domain.ObjectRelationship;
import io.blocktics.objects.service.ObjectSchemaManager;
import io.blocktics.platform.backup.BackupCategory;
import io.blocktics.platform.backup.BackupContext;
import io.blocktics.platform.backup.BackupContribution;
import io.blocktics.platform.backup.BackupDescriptor;
import io.blocktics.platform.backup.BackupReader;
import io.blocktics.platform.backup.BackupScope;
import io.blocktics.platform.backup.BackupWriter;
import io.blocktics.platform.backup.RestoreContext;
import io.blocktics.platform.backup.RestoreReport;
import io.blocktics.platform.backup.RestoreTables;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Contribuidor de respaldo de Objetos Dinámicos ({@code module-objects}, ADR-0060).
 * Exporta definiciones, relaciones y registros de las tablas físicas {@code obj_*}.
 */
@Component
public class ObjectsBackupContribution implements BackupContribution {

    private static final Pattern SAFE_OBJ_TABLE = Pattern.compile("^obj_[a-z0-9_]{1,90}$");

    private static final BackupDescriptor DESCRIPTOR = new BackupDescriptor(
            "module-objects",
            "Objetos Dinámicos y Registros",
            "1.0.0",
            65,   // después de app-cms: los objetos pueden ser de un sitio
            Set.of(BackupScope.INSTANCE, BackupScope.SITE),
            Set.of(BackupCategory.CONFIG, BackupCategory.DATA)
    );

    private final JdbcTemplate jdbc;
    private final ObjectSchemaManager schema;
    private final ObjectMapper mapper;

    public ObjectsBackupContribution(JdbcTemplate jdbc, ObjectSchemaManager schema, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.schema = schema;
        this.mapper = mapper;
    }

    @Override
    public BackupDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void exportConfig(BackupContext ctx, BackupWriter writer) throws IOException {
        UUID instanceId = ctx.instanceId();
        UUID siteId = ctx.siteId();

        List<Map<String, Object>> definitions = ctx.isSiteScoped()
                ? jdbc.queryForList(
                "SELECT id, instance_id, site_id, name, plural_name, code, table_name, description, status, " +
                        "fields::text AS fields, site_scoped, admin_view::text AS admin_view, created_at, updated_at " +
                        "FROM object_definitions WHERE instance_id = ? AND (site_id IS NULL OR site_id = ?) ORDER BY code",
                instanceId, siteId)
                : jdbc.queryForList(
                "SELECT id, instance_id, site_id, name, plural_name, code, table_name, description, status, " +
                        "fields::text AS fields, site_scoped, admin_view::text AS admin_view, created_at, updated_at " +
                        "FROM object_definitions WHERE instance_id = ? ORDER BY code",
                instanceId);
        writer.writeJson("object-definitions.json", normalizeRows(definitions));

        List<Map<String, Object>> relationships = jdbc.queryForList(
                "SELECT id, instance_id, source_object_id, target_object_id, name, label, relationship_type, " +
                        "fk_column_name, join_table_name, applied_to_db, created_at, updated_at " +
                        "FROM object_relationships WHERE instance_id = ? ORDER BY name",
                instanceId
        );
        writer.writeJson("object-relationships.json", normalizeRows(relationships));
    }

    @Override
    public void exportData(BackupContext ctx, BackupWriter writer) throws IOException {
        UUID instanceId = ctx.instanceId();
        UUID siteId = ctx.siteId();

        List<Map<String, Object>> definitions = ctx.isSiteScoped()
                ? jdbc.queryForList(
                "SELECT code, table_name FROM object_definitions " +
                        "WHERE instance_id = ? AND status = 'PUBLISHED' AND (site_id IS NULL OR site_id = ?) ORDER BY code",
                instanceId, siteId)
                : jdbc.queryForList(
                "SELECT code, table_name FROM object_definitions " +
                        "WHERE instance_id = ? AND status = 'PUBLISHED' ORDER BY code",
                instanceId);

        Set<Object> exportedIds = new HashSet<>();
        for (Map<String, Object> def : definitions) {
            String code = String.valueOf(def.get("code"));
            String tableName = String.valueOf(def.get("table_name"));
            if (!SAFE_OBJ_TABLE.matcher(tableName).matches()) {
                writer.addWarning("Tabla dinámica omitida por nombre no conforme: " + tableName);
                continue;
            }
            Boolean tableExists = jdbc.queryForObject(
                    "SELECT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema = 'public' AND table_name = ?)",
                    Boolean.class, tableName);
            if (!Boolean.TRUE.equals(tableExists)) {
                continue;
            }

            boolean hasSiteCol = Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT EXISTS (SELECT 1 FROM information_schema.columns " +
                            "WHERE table_schema = 'public' AND table_name = ? AND column_name = 'site_id')",
                    Boolean.class, tableName));

            List<Map<String, Object>> rows;
            if (ctx.isSiteScoped() && hasSiteCol) {
                rows = jdbc.queryForList(
                        "SELECT * FROM " + tableName + " WHERE instance_id = ? AND (site_id IS NULL OR site_id = ?) ORDER BY created_at",
                        instanceId, siteId);
            } else {
                rows = jdbc.queryForList(
                        "SELECT * FROM " + tableName + " WHERE instance_id = ? ORDER BY created_at",
                        instanceId);
            }

            try (BackupWriter.NdjsonRecordWriter ndjson = writer.openNdjson(recordsFile(code))) {
                for (Map<String, Object> row : rows) {
                    exportedIds.add(row.get("id"));
                    ndjson.writeRecord(normalizeRow(row));
                }
            }
        }

        // Relaciones N:M: solo entre registros incluidos en el respaldo
        for (Map<String, Object> rel : jdbc.queryForList(
                "SELECT id, join_table_name FROM object_relationships WHERE instance_id = ? " +
                        "AND join_table_name IS NOT NULL AND applied_to_db ORDER BY id", instanceId)) {
            String joinTable = String.valueOf(rel.get("join_table_name"));
            if (!SAFE_OBJ_TABLE.matcher(joinTable).matches() || !tableExists(joinTable)) continue;
            try (BackupWriter.NdjsonRecordWriter ndjson = writer.openNdjson(linksFile(rel.get("id")))) {
                for (Map<String, Object> link : jdbc.queryForList("SELECT source_id, target_id FROM " + joinTable)) {
                    if (exportedIds.contains(link.get("source_id")) && exportedIds.contains(link.get("target_id"))) {
                        ndjson.writeRecord(normalizeRow(link));
                    }
                }
            }
        }
    }

    private static String recordsFile(Object code) {
        return "records-" + String.valueOf(code).replaceAll("[^A-Za-z0-9._-]", "_") + ".ndjson";
    }

    private static String linksFile(Object relationshipId) {
        return "links-" + relationshipId + ".ndjson";
    }

    private boolean tableExists(String table) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT to_regclass(?) IS NOT NULL", Boolean.class, "public." + table));
    }

    @Override
    public RestoreReport restoreConfig(RestoreContext ctx, BackupReader reader) throws IOException {
        RestoreTables tables = new RestoreTables(jdbc, ctx);

        // Los nombres físicos existentes no cambian; los del archivo no son de confianza y solo se aceptan si son nuestros
        RestoreTables.Import definitions = tables.into("object_definitions").naturalKey("code")
                .reference("site_id", "sites").insertOnly("table_name");
        List<UUID> restored = new ArrayList<>();
        for (Map<String, Object> def : reader.readRows("object-definitions.json")) {
            def.put("table_name", ownTable(ctx, "obj_", def.get("table_name"))
                    ? def.get("table_name") : schema.buildTableName(ctx.instanceId()));
            if (isPublished(ctx, def.get("code"))) {
                def.put("status", ObjectDefinition.ObjectStatus.PUBLISHED.name());   // su tabla ya está en uso
            }
            UUID id = definitions.row(def);
            if (id != null) restored.add(id);
        }
        if (!ctx.dryRun()) {
            restored.stream().map(this::load).filter(ObjectDefinition::isPublished).forEach(schema::publishTable);
        }

        RestoreTables.Import relationships = tables.into("object_relationships").naturalKey("source_object_id", "name")
                .reference("source_object_id", "object_definitions").reference("target_object_id", "object_definitions")
                .insertOnly("fk_column_name", "join_table_name", "applied_to_db", "relationship_type");
        for (Map<String, Object> rel : reader.readRows("object-relationships.json")) {
            if (rel.get("fk_column_name") != null && !String.valueOf(rel.get("fk_column_name")).matches("fk_[a-z0-9_]{1,50}")) {
                rel.put("fk_column_name", schema.buildFkColumnName());
            }
            if (rel.get("join_table_name") != null && !ownTable(ctx, "obj_rel_", rel.get("join_table_name"))) {
                rel.put("join_table_name", schema.buildJoinTableName(ctx.instanceId()));
            }
            rel.put("applied_to_db", false);
            UUID id = relationships.row(rel);
            if (id != null && !ctx.dryRun()) applyRelationship(id);
        }
        return tables.report(DESCRIPTOR.moduleId());
    }

    @Override
    public RestoreReport restoreData(RestoreContext ctx, BackupReader reader) throws IOException {
        RestoreTables tables = new RestoreTables(jdbc, ctx);
        List<Map<String, Object>> definitions = reader.readRows("object-definitions.json");
        List<Map<String, Object>> relationships = reader.readRows("object-relationships.json");
        Map<Object, String> tableByObject = new HashMap<>();
        definitions.forEach(def -> tableByObject.put(def.get("id"), currentTable(ctx, def.get("code"))));

        List<RestoreTables.Import> imports = new ArrayList<>();
        for (Map<String, Object> def : definitions) {
            String table = tableByObject.get(def.get("id"));
            RestoreTables.Import records = tables.into(table).as("records:" + def.get("id")).reference("site_id", "sites");
            Map<String, String> renamed = new HashMap<>();
            for (Map<String, Object> rel : relationships) {
                Object archivedColumn = rel.get("fk_column_name");
                if (archivedColumn == null || !def.get("id").equals(rel.get("target_object_id"))
                        || !tableByObject.containsKey(rel.get("source_object_id"))) continue;
                String column = currentColumn(ctx, rel);
                if (column == null) continue;
                renamed.put(archivedColumn.toString(), column);
                records.laterReference(column, "records:" + rel.get("source_object_id"),
                        tableByObject.get(rel.get("source_object_id")));
            }
            reader.forEachRow(recordsFile(def.get("code")), row -> {
                renamed.forEach((from, to) -> {
                    if (!from.equals(to) && row.containsKey(from)) row.put(to, row.remove(from));
                });
                records.row(row);
            });
            imports.add(records);
        }
        imports.forEach(RestoreTables.Import::finish);

        for (Map<String, Object> rel : relationships) {
            if (rel.get("join_table_name") == null || !tableByObject.containsKey(rel.get("source_object_id"))
                    || !tableByObject.containsKey(rel.get("target_object_id"))) continue;
            UUID id = ctx.ids().find("object_relationships", RestoreTables.uuid(rel.get("id")));
            List<String> joinTables = jdbc.queryForList(
                    "SELECT join_table_name FROM object_relationships WHERE id = ? AND instance_id = ? "
                            + "AND join_table_name IS NOT NULL AND applied_to_db", String.class, id, ctx.instanceId());
            reader.forEachRow(linksFile(rel.get("id")), link -> {
                UUID source = recordId(tables, tableByObject, rel.get("source_object_id"), link.get("source_id"));
                UUID target = recordId(tables, tableByObject, rel.get("target_object_id"), link.get("target_id"));
                if (source == null || target == null || (joinTables.isEmpty() && !ctx.dryRun())) {
                    tables.skip("Relaciones entre registros omitidas: falta alguno de los dos");
                    return;
                }
                boolean linked = !joinTables.isEmpty() && Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM "
                        + schema.requireSafeIdentifier(joinTables.getFirst(), "joinTableName")
                        + " WHERE source_id = ? AND target_id = ?)", Boolean.class, source, target));
                if (linked) {
                    tables.countSkipped();
                    return;
                }
                tables.countCreated();
                if (!ctx.dryRun()) {
                    jdbc.update("INSERT INTO " + joinTables.getFirst() + " (source_id, target_id) VALUES (?, ?)", source, target);
                }
            });
        }
        return tables.report(DESCRIPTOR.moduleId());
    }

    private static UUID recordId(RestoreTables tables, Map<Object, String> tableByObject, Object objectId, Object recordId) {
        return tables.resolve("records:" + objectId, tableByObject.get(objectId), RestoreTables.uuid(recordId));
    }

    /** Un nombre con el prefijo de esta instancia (ver {@link ObjectSchemaManager#buildTableName}) y sin otro dueño. */
    private boolean ownTable(RestoreContext ctx, String prefix, Object name) {
        String tenant = ctx.instanceId().toString().substring(0, 8);
        return name != null && name.toString().matches(prefix + tenant + "_[0-9a-f]{12}")
                && Boolean.FALSE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM object_definitions "
                + "WHERE table_name = ? AND instance_id <> ?) OR EXISTS (SELECT 1 FROM object_relationships "
                + "WHERE join_table_name = ? AND instance_id <> ?)", Boolean.class,
                name.toString(), ctx.instanceId(), name.toString(), ctx.instanceId()));
    }

    private boolean isPublished(RestoreContext ctx, Object code) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM object_definitions "
                + "WHERE instance_id = ? AND code = ? AND status = 'PUBLISHED')", Boolean.class,
                ctx.instanceId(), RestoreTables.text(code)));
    }

    /** Tabla del objeto en esta instancia; una que no existe todavía, en simulación, solo cuenta altas. */
    private String currentTable(RestoreContext ctx, Object code) {
        List<String> tables = jdbc.queryForList(
                "SELECT table_name FROM object_definitions WHERE instance_id = ? AND code = ?", String.class,
                ctx.instanceId(), RestoreTables.text(code));
        return tables.isEmpty() ? "obj_pendiente" : schema.requireSafeIdentifier(tables.getFirst(), "tableName");
    }

    private String currentColumn(RestoreContext ctx, Map<String, Object> rel) {
        UUID id = ctx.ids().find("object_relationships", RestoreTables.uuid(rel.get("id")));
        List<String> columns = jdbc.queryForList("SELECT fk_column_name FROM object_relationships WHERE id = ? "
                + "AND instance_id = ? AND fk_column_name IS NOT NULL", String.class, id, ctx.instanceId());
        if (columns.isEmpty()) return ctx.dryRun() ? rel.get("fk_column_name").toString() : null;
        return schema.requireSafeIdentifier(columns.getFirst(), "fkColumnName");
    }

    /** Entidad suelta con lo que necesita {@link ObjectSchemaManager}: la sesión de JPA podría tener la versión anterior. */
    private ObjectDefinition load(UUID id) {
        return jdbc.queryForObject("SELECT name, code, table_name, status, site_scoped, fields::text FROM object_definitions "
                + "WHERE id = ?", (rs, n) -> {
            ObjectDefinition def = new ObjectDefinition();
            def.setName(rs.getString(1));
            def.setCode(rs.getString(2));
            def.setTableName(rs.getString(3));
            def.setStatus(ObjectDefinition.ObjectStatus.valueOf(rs.getString(4)));
            def.setSiteScoped(rs.getBoolean(5));
            String fields = rs.getString(6);
            def.setFields(fields == null ? List.of() : mapper.readValue(fields, new TypeReference<List<Map<String, Object>>>() {}));
            return def;
        }, id);
    }

    private void applyRelationship(UUID id) {
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM object_relationships WHERE id = ?", id);
        ObjectDefinition source = load((UUID) row.get("source_object_id"));
        ObjectDefinition target = load((UUID) row.get("target_object_id"));
        if (!source.isPublished() || !target.isPublished()) return;
        ObjectRelationship rel = new ObjectRelationship();
        rel.setLabel(RestoreTables.text(row.get("label")));
        rel.setRelationshipType(ObjectRelationship.RelationshipType.valueOf(row.get("relationship_type").toString()));
        rel.setFkColumnName(RestoreTables.text(row.get("fk_column_name")));
        rel.setJoinTableName(RestoreTables.text(row.get("join_table_name")));
        schema.applyRelationship(rel, source, target);
        jdbc.update("UPDATE object_relationships SET applied_to_db = TRUE WHERE id = ?", id);
    }

    private static List<Map<String, Object>> normalizeRows(List<Map<String, Object>> rows) {
        return rows.stream().map(ObjectsBackupContribution::normalizeRow).toList();
    }

    private static Map<String, Object> normalizeRow(Map<String, Object> row) {
        Map<String, Object> out = new LinkedHashMap<>();
        row.forEach((k, v) -> out.put(k, normalizeValue(v)));
        return out;
    }

    private static Object normalizeValue(Object val) {
        if (val == null) return null;
        if (val instanceof UUID u) return u.toString();
        if (val instanceof Timestamp ts) return ts.toInstant().toString();
        if (val instanceof String || val instanceof Number || val instanceof Boolean) return val;
        return val.toString();
    }
}
