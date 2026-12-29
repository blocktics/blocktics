package io.blocktics.apps.workflows.backup;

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

import java.io.IOException;
import java.sql.Timestamp;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Contribuidor de respaldo de {@code app-workflows} (ADR-0060).
 * Exporta definiciones, pasos, instancias y logs de ejecución (excluyendo {@code submitter_ip}).
 */
@Component
public class WorkflowsBackupContribution implements BackupContribution {

    private static final BackupDescriptor DESCRIPTOR = new BackupDescriptor(
            "app-workflows",
            "Flujos de Trabajo y Ejecuciones",
            "1.0.0",
            70,
            Set.of(BackupScope.INSTANCE, BackupScope.SITE),
            Set.of(BackupCategory.CONFIG, BackupCategory.DATA)
    );

    private final JdbcTemplate jdbc;

    public WorkflowsBackupContribution(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public BackupDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void exportConfig(BackupContext ctx, BackupWriter writer) throws IOException {
        UUID instanceId = ctx.instanceId();
        UUID siteId = ctx.siteId();

        List<Map<String, Object>> defs = ctx.isSiteScoped()
                ? jdbc.queryForList(
                "SELECT id, instance_id, site_id, name, slug, code, description, category, status, " +
                        "definition_version, settings_json, created_at, updated_at " +
                        "FROM wf_definitions WHERE instance_id = ? AND (site_id IS NULL OR site_id = ?) ORDER BY slug",
                instanceId, siteId)
                : jdbc.queryForList(
                "SELECT id, instance_id, site_id, name, slug, code, description, category, status, " +
                        "definition_version, settings_json, created_at, updated_at " +
                        "FROM wf_definitions WHERE instance_id = ? ORDER BY slug",
                instanceId);
        writer.writeJson("definitions.json", normalizeRows(defs));

        List<Map<String, Object>> steps = ctx.isSiteScoped()
                ? jdbc.queryForList(
                "SELECT s.id, s.workflow_id, s.step_key, s.title, s.step_type, s.order_index, " +
                        "s.schema_data, s.transitions_json, s.created_at, s.updated_at " +
                        "FROM wf_steps s JOIN wf_definitions d ON d.id = s.workflow_id " +
                        "WHERE d.instance_id = ? AND (d.site_id IS NULL OR d.site_id = ?) " +
                        "ORDER BY s.workflow_id, s.order_index",
                instanceId, siteId)
                : jdbc.queryForList(
                "SELECT s.id, s.workflow_id, s.step_key, s.title, s.step_type, s.order_index, " +
                        "s.schema_data, s.transitions_json, s.created_at, s.updated_at " +
                        "FROM wf_steps s JOIN wf_definitions d ON d.id = s.workflow_id " +
                        "WHERE d.instance_id = ? ORDER BY s.workflow_id, s.order_index",
                instanceId);
        writer.writeJson("steps.json", normalizeRows(steps));
    }

    @Override
    public void exportData(BackupContext ctx, BackupWriter writer) throws IOException {
        UUID instanceId = ctx.instanceId();
        UUID siteId = ctx.siteId();

        // Excluye explícitamente submitter_ip (PII)
        List<Map<String, Object>> instances = ctx.isSiteScoped()
                ? jdbc.queryForList(
                "SELECT i.id, i.instance_id, i.workflow_id, i.user_id, i.current_step_key, i.status, " +
                        "i.context_data, i.created_at, i.updated_at " +
                        "FROM wf_instances i JOIN wf_definitions d ON d.id = i.workflow_id " +
                        "WHERE i.instance_id = ? AND (d.site_id IS NULL OR d.site_id = ?) ORDER BY i.created_at",
                instanceId, siteId)
                : jdbc.queryForList(
                "SELECT id, instance_id, workflow_id, user_id, current_step_key, status, " +
                        "context_data, created_at, updated_at " +
                        "FROM wf_instances WHERE instance_id = ? ORDER BY created_at",
                instanceId);
        try (BackupWriter.NdjsonRecordWriter ndjson = writer.openNdjson("instances.ndjson")) {
            for (Map<String, Object> row : instances) {
                ndjson.writeRecord(normalizeRow(row));
            }
        }

        List<Map<String, Object>> stepLogs = ctx.isSiteScoped()
                ? jdbc.queryForList(
                "SELECT l.id, l.instance_id, l.workflow_instance_id, l.step_key, l.step_data, " +
                        "l.result_transition, l.created_at " +
                        "FROM wf_step_logs l JOIN wf_instances i ON i.id = l.workflow_instance_id " +
                        "JOIN wf_definitions d ON d.id = i.workflow_id " +
                        "WHERE l.instance_id = ? AND (d.site_id IS NULL OR d.site_id = ?) ORDER BY l.created_at",
                instanceId, siteId)
                : jdbc.queryForList(
                "SELECT id, instance_id, workflow_instance_id, step_key, step_data, result_transition, created_at " +
                        "FROM wf_step_logs WHERE instance_id = ? ORDER BY created_at",
                instanceId);
        try (BackupWriter.NdjsonRecordWriter ndjson = writer.openNdjson("step-logs.ndjson")) {
            for (Map<String, Object> row : stepLogs) {
                ndjson.writeRecord(normalizeRow(row));
            }
        }
    }

    @Override
    public RestoreReport restoreConfig(RestoreContext ctx, BackupReader reader) throws IOException {
        RestoreTables tables = new RestoreTables(jdbc, ctx);
        reader.readRows("definitions.json").forEach(
                tables.into("wf_definitions").naturalKey("slug").reference("site_id", "sites")::row);

        RestoreTables.Import steps = tables.into("wf_steps").ownedBy("workflow_id", "wf_definitions").naturalKey("step_key");
        Map<UUID, Set<String>> restoredSteps = new HashMap<>();
        for (Map<String, Object> step : reader.readRows("steps.json")) {
            steps.row(step);
            UUID workflow = tables.resolve("wf_definitions", RestoreTables.uuid(step.get("workflow_id")));
            if (workflow != null) {
                restoredSteps.computeIfAbsent(workflow, k -> new HashSet<>()).add(RestoreTables.text(step.get("step_key")));
            }
        }
        restoredSteps.forEach((workflow, keys) -> {
            List<String> current = jdbc.queryForList(
                    "SELECT step_key FROM wf_steps WHERE workflow_id = ?", String.class, workflow);
            if (!keys.containsAll(current)) {
                tables.warn("Flujos con pasos añadidos después del respaldo: se conservan; revise su orden");
            }
        });
        return tables.report(DESCRIPTOR.moduleId());
    }

    /** Solo repone ejecuciones que faltan: devolver una existente a un estado anterior la volvería a ejecutar. */
    @Override
    public RestoreReport restoreData(RestoreContext ctx, BackupReader reader) throws IOException {
        RestoreTables tables = new RestoreTables(jdbc, ctx);
        reader.forEachRow("instances.ndjson", tables.into("wf_instances").createOnly()
                .reference("workflow_id", "wf_definitions").optionalReference("user_id", "users")::row);
        reader.forEachRow("step-logs.ndjson", tables.into("wf_step_logs").createOnly()
                .reference("workflow_instance_id", "wf_instances")::row);
        return tables.report(DESCRIPTOR.moduleId());
    }

    private static List<Map<String, Object>> normalizeRows(List<Map<String, Object>> rows) {
        return rows.stream().map(WorkflowsBackupContribution::normalizeRow).toList();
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
