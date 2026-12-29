package io.blocktics.backup.contributor;

import io.blocktics.backup.security.BackupRedactor;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Contribuidor base de plataforma (ADR-0060): respalda todas las configuraciones transversales
 * realizadas desde el panel ({@code platform_module_settings}, {@code platform_message_overrides},
 * {@code configurations}, {@code app_installations} y metadatos seguros de la instancia).
 */
@Component
public class PlatformCoreBackupContribution implements BackupContribution {

    private static final BackupDescriptor DESCRIPTOR = new BackupDescriptor(
            "platform-core",
            "Configuración de Plataforma y Panel",
            "1.0.0",
            10,
            Set.of(BackupScope.INSTANCE, BackupScope.SITE),
            Set.of(BackupCategory.CONFIG)
    );

    private final JdbcTemplate jdbc;

    public PlatformCoreBackupContribution(JdbcTemplate jdbc) {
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

        // 1. Metadatos seguros de la instancia
        List<Map<String, Object>> instances = jdbc.queryForList(
                "SELECT id, name, domain, status, created_at, updated_at FROM instances WHERE id = ?",
                instanceId
        );
        writer.writeJson("instance.json", normalizeRows(instances));

        // 2. Ajustes en cascada de módulos (V46) con redacción automática de secretos
        List<Map<String, Object>> moduleSettings = ctx.isSiteScoped()
                ? jdbc.queryForList(
                "SELECT id, instance_id, site_id, module_id, setting_key, setting_value, created_at, updated_at " +
                        "FROM platform_module_settings WHERE instance_id = ? AND (site_id IS NULL OR site_id = ?) " +
                        "ORDER BY module_id, setting_key",
                instanceId, siteId)
                : jdbc.queryForList(
                "SELECT id, instance_id, site_id, module_id, setting_key, setting_value, created_at, updated_at " +
                        "FROM platform_module_settings WHERE instance_id = ? ORDER BY module_id, site_id NULLS FIRST, setting_key",
                instanceId);

        int redactedSettings = 0;
        List<Map<String, Object>> sanitizedSettings = normalizeRows(moduleSettings);
        for (Map<String, Object> row : sanitizedSettings) {
            String key = row.get("setting_key") != null ? row.get("setting_key").toString() : "";
            if (BackupRedactor.isSensitiveKey(key) && row.get("setting_value") != null) {
                row.put("setting_value", BackupRedactor.REDACTED_PLACEHOLDER);
                redactedSettings++;
            }
        }
        writer.writeJson("module-settings.json", sanitizedSettings);
        if (redactedSettings > 0) {
            writer.addWarning(redactedSettings + " ajuste(s) sensible(s) en platform_module_settings fueron redactados (__REDACTED__).");
        }

        // 3. Copy overrides / i18n (V46)
        List<Map<String, Object>> messageOverrides = ctx.isSiteScoped()
                ? jdbc.queryForList(
                "SELECT id, instance_id, site_id, module_id, locale, message_key, message_value, created_at, updated_at " +
                        "FROM platform_message_overrides WHERE instance_id = ? AND (site_id IS NULL OR site_id = ?) " +
                        "ORDER BY module_id, locale, message_key",
                instanceId, siteId)
                : jdbc.queryForList(
                "SELECT id, instance_id, site_id, module_id, locale, message_key, message_value, created_at, updated_at " +
                        "FROM platform_message_overrides WHERE instance_id = ? ORDER BY module_id, locale, message_key",
                instanceId);
        writer.writeJson("message-overrides.json", normalizeRows(messageOverrides));

        // 4. Configuraciones multi-nivel (V2) con redacción automática de secretos
        List<Map<String, Object>> configurations = ctx.isSiteScoped()
                ? jdbc.queryForList(
                "SELECT id, instance_id, organization_id, site_id, page_id, category, key, value::text AS value, " +
                        "type, description, is_active, created_at, updated_at " +
                        "FROM configurations WHERE instance_id = ? AND (site_id IS NULL OR site_id = ?) " +
                        "ORDER BY category, key",
                instanceId, siteId)
                : jdbc.queryForList(
                "SELECT id, instance_id, organization_id, site_id, page_id, category, key, value::text AS value, " +
                        "type, description, is_active, created_at, updated_at " +
                        "FROM configurations WHERE instance_id = ? ORDER BY category, key",
                instanceId);

        int redactedConfigs = 0;
        List<Map<String, Object>> sanitizedConfigs = normalizeRows(configurations);
        for (Map<String, Object> row : sanitizedConfigs) {
            String key = row.get("key") != null ? row.get("key").toString() : "";
            if (BackupRedactor.isSensitiveKey(key) && row.get("value") != null) {
                row.put("value", BackupRedactor.REDACTED_PLACEHOLDER);
                redactedConfigs++;
            }
        }
        writer.writeJson("configurations.json", sanitizedConfigs);
        if (redactedConfigs > 0) {
            writer.addWarning(redactedConfigs + " configuración(es) sensible(s) en configurations fueron redactadas (__REDACTED__).");
        }

        // 5. Apps instaladas (nivel instancia)
        if (!ctx.isSiteScoped()) {
            List<Map<String, Object>> apps = jdbc.queryForList(
                    "SELECT id, instance_id, app_name, app_version, status, installed_at, enabled_at, disabled_at, " +
                            "install_config::text AS install_config " +
                            "FROM app_installations WHERE instance_id = ? ORDER BY app_name",
                    instanceId
            );
            writer.writeJson("app-installations.json", normalizeRows(apps));
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public RestoreReport restoreConfig(RestoreContext ctx, BackupReader reader) throws IOException {
        UUID instanceId = ctx.instanceId();
        long created = 0L;
        long updated = 0L;
        long skipped = 0L;
        List<String> warnings = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        RestoreTables tables = new RestoreTables(jdbc, ctx);

        // 1. Restaurar platform_module_settings (respetando __REDACTED__)
        Optional<List> rawSettings = reader.readJson("module-settings.json", List.class);
        if (rawSettings.isPresent()) {
            for (Object obj : rawSettings.get()) {
                if (!(obj instanceof Map<?, ?> row)) continue;
                String moduleId = str(row.get("module_id"));
                String key = str(row.get("setting_key"));
                String value = str(row.get("setting_value"));
                UUID archivedSite = parseUuid(row.get("site_id"));
                UUID siteId = tables.resolve("sites", archivedSite);

                if (moduleId == null || key == null || (archivedSite != null && siteId == null)) {
                    skipped++;
                    continue;
                }
                if (BackupRedactor.REDACTED_PLACEHOLDER.equals(value)) {
                    skipped++;
                    warnings.add("Ajuste secreto omitido (reconfigurar manualmente): " + moduleId + "." + key);
                    continue;
                }

                Integer count = siteId == null
                        ? jdbc.queryForObject(
                        "SELECT COUNT(*) FROM platform_module_settings WHERE instance_id = ? AND site_id IS NULL AND module_id = ? AND setting_key = ?",
                        Integer.class, instanceId, moduleId, key)
                        : jdbc.queryForObject(
                        "SELECT COUNT(*) FROM platform_module_settings WHERE instance_id = ? AND site_id = ? AND module_id = ? AND setting_key = ?",
                        Integer.class, instanceId, siteId, moduleId, key);

                boolean exists = count != null && count > 0;
                if (exists) {
                    updated++;
                    if (!ctx.dryRun()) {
                        if (siteId == null) {
                            jdbc.update(
                                    "UPDATE platform_module_settings SET setting_value = ?, updated_at = CURRENT_TIMESTAMP, version = version + 1 " +
                                            "WHERE instance_id = ? AND site_id IS NULL AND module_id = ? AND setting_key = ?",
                                    value, instanceId, moduleId, key);
                        } else {
                            jdbc.update(
                                    "UPDATE platform_module_settings SET setting_value = ?, updated_at = CURRENT_TIMESTAMP, version = version + 1 " +
                                            "WHERE instance_id = ? AND site_id = ? AND module_id = ? AND setting_key = ?",
                                    value, instanceId, siteId, moduleId, key);
                        }
                    }
                } else {
                    created++;
                    if (!ctx.dryRun()) {
                        jdbc.update(
                                "INSERT INTO platform_module_settings (id, instance_id, site_id, module_id, setting_key, setting_value) " +
                                        "VALUES (gen_random_uuid(), ?, ?, ?, ?, ?)",
                                instanceId, siteId, moduleId, key, value);
                    }
                }
            }
        }

        // 2. Restaurar platform_message_overrides
        Optional<List> rawOverrides = reader.readJson("message-overrides.json", List.class);
        if (rawOverrides.isPresent()) {
            for (Object obj : rawOverrides.get()) {
                if (!(obj instanceof Map<?, ?> row)) continue;
                String moduleId = str(row.get("module_id"));
                String locale = str(row.get("locale"));
                String key = str(row.get("message_key"));
                String value = str(row.get("message_value"));
                UUID archivedSite = parseUuid(row.get("site_id"));
                UUID siteId = tables.resolve("sites", archivedSite);

                if (moduleId == null || locale == null || key == null || value == null
                        || (archivedSite != null && siteId == null)) {
                    skipped++;
                    continue;
                }

                Integer count = siteId == null
                        ? jdbc.queryForObject(
                        "SELECT COUNT(*) FROM platform_message_overrides WHERE instance_id = ? AND site_id IS NULL AND module_id = ? AND locale = ? AND message_key = ?",
                        Integer.class, instanceId, moduleId, locale, key)
                        : jdbc.queryForObject(
                        "SELECT COUNT(*) FROM platform_message_overrides WHERE instance_id = ? AND site_id = ? AND module_id = ? AND locale = ? AND message_key = ?",
                        Integer.class, instanceId, siteId, moduleId, locale, key);

                boolean exists = count != null && count > 0;
                if (exists) {
                    updated++;
                    if (!ctx.dryRun()) {
                        if (siteId == null) {
                            jdbc.update(
                                    "UPDATE platform_message_overrides SET message_value = ?, updated_at = CURRENT_TIMESTAMP, version = version + 1 " +
                                            "WHERE instance_id = ? AND site_id IS NULL AND module_id = ? AND locale = ? AND message_key = ?",
                                    value, instanceId, moduleId, locale, key);
                        } else {
                            jdbc.update(
                                    "UPDATE platform_message_overrides SET message_value = ?, updated_at = CURRENT_TIMESTAMP, version = version + 1 " +
                                            "WHERE instance_id = ? AND site_id = ? AND module_id = ? AND locale = ? AND message_key = ?",
                                    value, instanceId, siteId, moduleId, locale, key);
                        }
                    }
                } else {
                    created++;
                    if (!ctx.dryRun()) {
                        jdbc.update(
                                "INSERT INTO platform_message_overrides (id, instance_id, site_id, module_id, locale, message_key, message_value) " +
                                        "VALUES (gen_random_uuid(), ?, ?, ?, ?, ?, ?)",
                                instanceId, siteId, moduleId, locale, key, value);
                    }
                }
            }
        }

        return new RestoreReport(DESCRIPTOR.moduleId(), true, created, updated, skipped, warnings, errors);
    }

    private static String str(Object val) {
        return val == null ? null : val.toString();
    }

    private static UUID parseUuid(Object val) {
        if (val == null) return null;
        String s = val.toString().trim();
        if (s.isEmpty()) return null;
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static List<Map<String, Object>> normalizeRows(List<Map<String, Object>> rows) {
        return rows.stream().map(row -> {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<String, Object> e : row.entrySet()) {
                out.put(e.getKey(), normalizeValue(e.getValue()));
            }
            return out;
        }).toList();
    }

    private static Object normalizeValue(Object val) {
        if (val == null) return null;
        if (val instanceof UUID u) return u.toString();
        if (val instanceof Timestamp ts) return ts.toInstant().toString();
        if (val instanceof java.time.temporal.TemporalAccessor) return val.toString();
        if (val instanceof String || val instanceof Number || val instanceof Boolean) return val;
        return val.toString();
    }
}
