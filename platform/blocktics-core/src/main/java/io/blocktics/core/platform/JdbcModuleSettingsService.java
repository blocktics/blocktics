package io.blocktics.core.platform;

import io.blocktics.platform.settings.ModuleSettingsService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Implementación JDBC de {@link ModuleSettingsService} con resolución en cascada
 * {@code Default → Instancia → Sitio} respaldada por {@code platform_module_settings}.
 */
@Service
public class JdbcModuleSettingsService implements ModuleSettingsService {

    private final JdbcTemplate jdbcTemplate;

    public JdbcModuleSettingsService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> get(String moduleId, String key, UUID instanceId, UUID siteId) {
        if (moduleId == null || key == null || instanceId == null) {
            return Optional.empty();
        }
        if (siteId != null) {
            List<String> siteValues = jdbcTemplate.query(
                "SELECT setting_value FROM platform_module_settings " +
                "WHERE instance_id = ? AND site_id = ? AND module_id = ? AND setting_key = ?",
                (rs, rowNum) -> rs.getString("setting_value"),
                instanceId, siteId, moduleId, key
            );
            if (!siteValues.isEmpty()) {
                return Optional.ofNullable(siteValues.get(0));
            }
        }
        List<String> instanceValues = jdbcTemplate.query(
            "SELECT setting_value FROM platform_module_settings " +
            "WHERE instance_id = ? AND site_id IS NULL AND module_id = ? AND setting_key = ?",
            (rs, rowNum) -> rs.getString("setting_value"),
            instanceId, moduleId, key
        );
        return instanceValues.isEmpty() ? Optional.empty() : Optional.ofNullable(instanceValues.get(0));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, String> getAllResolved(String moduleId, UUID instanceId, UUID siteId) {
        Map<String, String> resolved = new LinkedHashMap<>();
        if (moduleId == null || instanceId == null) {
            return resolved;
        }
        jdbcTemplate.query(
            "SELECT setting_key, setting_value FROM platform_module_settings " +
            "WHERE instance_id = ? AND site_id IS NULL AND module_id = ? ORDER BY setting_key",
            rs -> {
                resolved.put(rs.getString("setting_key"), rs.getString("setting_value"));
            },
            instanceId, moduleId
        );
        if (siteId != null) {
            jdbcTemplate.query(
                "SELECT setting_key, setting_value FROM platform_module_settings " +
                "WHERE instance_id = ? AND site_id = ? AND module_id = ? ORDER BY setting_key",
                rs -> {
                    resolved.put(rs.getString("setting_key"), rs.getString("setting_value"));
                },
                instanceId, siteId, moduleId
            );
        }
        return resolved;
    }

    @Override
    @Transactional
    public void setInstanceValue(String moduleId, String key, UUID instanceId, String value) {
        int updated = jdbcTemplate.update(
            "UPDATE platform_module_settings SET setting_value = ?, updated_at = CURRENT_TIMESTAMP, version = version + 1 " +
            "WHERE instance_id = ? AND site_id IS NULL AND module_id = ? AND setting_key = ?",
            value, instanceId, moduleId, key
        );
        if (updated == 0) {
            jdbcTemplate.update(
                "INSERT INTO platform_module_settings (id, instance_id, site_id, module_id, setting_key, setting_value) " +
                "VALUES (?, ?, NULL, ?, ?, ?)",
                UUID.randomUUID(), instanceId, moduleId, key, value
            );
        }
    }

    @Override
    @Transactional
    public void setSiteValue(String moduleId, String key, UUID instanceId, UUID siteId, String value) {
        if (siteId == null) {
            setInstanceValue(moduleId, key, instanceId, value);
            return;
        }
        int updated = jdbcTemplate.update(
            "UPDATE platform_module_settings SET setting_value = ?, updated_at = CURRENT_TIMESTAMP, version = version + 1 " +
            "WHERE instance_id = ? AND site_id = ? AND module_id = ? AND setting_key = ?",
            value, instanceId, siteId, moduleId, key
        );
        if (updated == 0) {
            jdbcTemplate.update(
                "INSERT INTO platform_module_settings (id, instance_id, site_id, module_id, setting_key, setting_value) " +
                "VALUES (?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), instanceId, siteId, moduleId, key, value
            );
        }
    }

    @Override
    @Transactional
    public void clearSiteOverride(String moduleId, String key, UUID instanceId, UUID siteId) {
        if (siteId == null) {
            return;
        }
        jdbcTemplate.update(
            "DELETE FROM platform_module_settings WHERE instance_id = ? AND site_id = ? AND module_id = ? AND setting_key = ?",
            instanceId, siteId, moduleId, key
        );
    }
}
