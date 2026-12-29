package io.blocktics.core.platform;

import io.blocktics.platform.i18n.MessageOverrideService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Implementación JDBC de {@link MessageOverrideService} con cascada
 * {@code Sitio (tag → idioma) → Instancia (tag → idioma) → Default}.
 */
@Service
public class JdbcMessageOverrideService implements MessageOverrideService {

    private final JdbcTemplate jdbcTemplate;

    public JdbcMessageOverrideService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional(readOnly = true)
    public String resolve(String moduleId, String key, Locale locale, UUID instanceId, UUID siteId,
                          String defaultText, Object... args) {
        String template = findOverride(moduleId, key, locale, instanceId, siteId).orElse(defaultText);
        if (template == null) {
            return key;
        }
        if (args == null || args.length == 0) {
            return template;
        }
        try {
            return MessageFormat.format(template, args);
        } catch (IllegalArgumentException e) {
            return template;
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, String> listOverrides(String moduleId, String locale, UUID instanceId, UUID siteId) {
        Map<String, String> overrides = new LinkedHashMap<>();
        if (moduleId == null || locale == null || instanceId == null) {
            return overrides;
        }
        String normLocale = normalizeLocale(locale);
        jdbcTemplate.query(
            "SELECT message_key, message_value FROM platform_message_overrides " +
            "WHERE instance_id = ? AND site_id IS NULL AND module_id = ? AND locale = ? ORDER BY message_key",
            rs -> {
                overrides.put(rs.getString("message_key"), rs.getString("message_value"));
            },
            instanceId, moduleId, normLocale
        );
        if (siteId != null) {
            jdbcTemplate.query(
                "SELECT message_key, message_value FROM platform_message_overrides " +
                "WHERE instance_id = ? AND site_id = ? AND module_id = ? AND locale = ? ORDER BY message_key",
                rs -> {
                    overrides.put(rs.getString("message_key"), rs.getString("message_value"));
                },
                instanceId, siteId, moduleId, normLocale
            );
        }
        return overrides;
    }

    @Override
    @Transactional
    public void saveOverride(String moduleId, String key, String locale, UUID instanceId, UUID siteId, String value) {
        String normLocale = normalizeLocale(locale);
        if (siteId == null) {
            int updated = jdbcTemplate.update(
                "UPDATE platform_message_overrides SET message_value = ?, updated_at = CURRENT_TIMESTAMP, version = version + 1 " +
                "WHERE instance_id = ? AND site_id IS NULL AND module_id = ? AND locale = ? AND message_key = ?",
                value, instanceId, moduleId, normLocale, key
            );
            if (updated == 0) {
                jdbcTemplate.update(
                    "INSERT INTO platform_message_overrides (id, instance_id, site_id, module_id, locale, message_key, message_value) " +
                    "VALUES (?, ?, NULL, ?, ?, ?, ?)",
                    UUID.randomUUID(), instanceId, moduleId, normLocale, key, value
                );
            }
            return;
        }

        int updated = jdbcTemplate.update(
            "UPDATE platform_message_overrides SET message_value = ?, updated_at = CURRENT_TIMESTAMP, version = version + 1 " +
            "WHERE instance_id = ? AND site_id = ? AND module_id = ? AND locale = ? AND message_key = ?",
            value, instanceId, siteId, moduleId, normLocale, key
        );
        if (updated == 0) {
            jdbcTemplate.update(
                "INSERT INTO platform_message_overrides (id, instance_id, site_id, module_id, locale, message_key, message_value) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), instanceId, siteId, moduleId, normLocale, key, value
            );
        }
    }

    @Override
    @Transactional
    public void deleteOverride(String moduleId, String key, String locale, UUID instanceId, UUID siteId) {
        String normLocale = normalizeLocale(locale);
        if (siteId == null) {
            jdbcTemplate.update(
                "DELETE FROM platform_message_overrides " +
                "WHERE instance_id = ? AND site_id IS NULL AND module_id = ? AND locale = ? AND message_key = ?",
                instanceId, moduleId, normLocale, key
            );
        } else {
            jdbcTemplate.update(
                "DELETE FROM platform_message_overrides " +
                "WHERE instance_id = ? AND site_id = ? AND module_id = ? AND locale = ? AND message_key = ?",
                instanceId, siteId, moduleId, normLocale, key
            );
        }
    }

    private Optional<String> findOverride(String moduleId, String key, Locale locale, UUID instanceId, UUID siteId) {
        if (moduleId == null || key == null || instanceId == null) {
            return Optional.empty();
        }
        List<String> candidates = localeCandidates(locale);
        if (siteId != null) {
            for (String candidate : candidates) {
                List<String> rows = jdbcTemplate.query(
                    "SELECT message_value FROM platform_message_overrides " +
                    "WHERE instance_id = ? AND site_id = ? AND module_id = ? AND locale = ? AND message_key = ?",
                    (rs, rowNum) -> rs.getString("message_value"),
                    instanceId, siteId, moduleId, candidate, key
                );
                if (!rows.isEmpty()) {
                    return Optional.ofNullable(rows.get(0));
                }
            }
        }
        for (String candidate : candidates) {
            List<String> rows = jdbcTemplate.query(
                "SELECT message_value FROM platform_message_overrides " +
                "WHERE instance_id = ? AND site_id IS NULL AND module_id = ? AND locale = ? AND message_key = ?",
                (rs, rowNum) -> rs.getString("message_value"),
                instanceId, moduleId, candidate, key
            );
            if (!rows.isEmpty()) {
                return Optional.ofNullable(rows.get(0));
            }
        }
        return Optional.empty();
    }

    static List<String> localeCandidates(Locale locale) {
        List<String> out = new ArrayList<>();
        if (locale == null) {
            out.add("es");
            return out;
        }
        String tag = normalizeLocale(locale.toLanguageTag());
        if (!tag.isBlank() && !"und".equalsIgnoreCase(tag)) {
            out.add(tag);
        }
        String lang = locale.getLanguage().toLowerCase(Locale.ROOT);
        if (!lang.isBlank() && !out.contains(lang)) {
            out.add(lang);
        }
        return out;
    }

    static String normalizeLocale(String locale) {
        if (locale == null || locale.isBlank()) {
            return "es";
        }
        return locale.trim().replace('_', '-');
    }
}
