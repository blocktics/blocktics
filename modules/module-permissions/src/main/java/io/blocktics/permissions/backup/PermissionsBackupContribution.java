package io.blocktics.permissions.backup;

import io.blocktics.auth.domain.Permission;
import io.blocktics.auth.domain.Role;
import io.blocktics.permissions.service.PermissionFacade;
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
import io.blocktics.platform.security.PermissionNames;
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
 * Contribuidor de respaldo de roles y permisos (ADR-0060).
 */
@Component
public class PermissionsBackupContribution implements BackupContribution {

    private static final BackupDescriptor DESCRIPTOR = new BackupDescriptor(
            "module-permissions",
            "Roles y Permisos",
            "1.0.0",
            20,
            Set.of(BackupScope.INSTANCE),
            Set.of(BackupCategory.CONFIG)
    );

    private final JdbcTemplate jdbc;

    public PermissionsBackupContribution(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public BackupDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void exportConfig(BackupContext ctx, BackupWriter writer) throws IOException {
        UUID instanceId = ctx.instanceId();

        List<Map<String, Object>> roles = jdbc.queryForList(
                "SELECT id, instance_id, name, description, level, scope, (instance_id IS NULL) AS is_system, " +
                        "created_at, updated_at " +
                        "FROM roles WHERE instance_id = ? OR instance_id IS NULL ORDER BY name",
                instanceId
        );
        writer.writeJson("roles.json", normalizeRows(roles));

        List<Map<String, Object>> permissions = jdbc.queryForList(
                "SELECT id, instance_id, name, module, label, group_name, description, scopes, origin, deprecated " +
                        "FROM permissions WHERE instance_id = ? OR instance_id IS NULL ORDER BY name",
                instanceId
        );
        writer.writeJson("permissions.json", normalizeRows(permissions));

        List<Map<String, Object>> rolePermissions = jdbc.queryForList(
                "SELECT rp.role_id, r.name AS role_name, rp.permission_id, p.name AS permission_name " +
                        "FROM role_permissions rp " +
                        "JOIN roles r ON r.id = rp.role_id " +
                        "JOIN permissions p ON p.id = rp.permission_id " +
                        "WHERE r.instance_id = ? OR r.instance_id IS NULL " +
                        "ORDER BY r.name, p.name",
                instanceId
        );
        writer.writeJson("role-permissions.json", normalizeRows(rolePermissions));
    }

    /**
     * Restaura los roles propios de la instancia con sus permisos. Los del sistema son comunes a todas: sus permisos solo
     * los cambia un SUPER_ADMIN. Un rol propio nunca puede llamarse como uno del sistema ni tener permisos reservados.
     */
    @Override
    public RestoreReport restoreConfig(RestoreContext ctx, BackupReader reader) throws IOException {
        RestoreTables tables = new RestoreTables(jdbc, ctx);
        boolean superAdmin = tables.actorIsSuperAdmin();
        boolean admin = tables.actorIsAdmin();
        int maxLevel = superAdmin ? PermissionFacade.MAX_CUSTOM_LEVEL : Role.PredefinedRoles.ADMIN.getLevel() - 1;

        RestoreTables.Import roles = tables.into("roles").naturalKey("name");
        Set<UUID> ownRoles = new HashSet<>();
        for (Map<String, Object> row : reader.readRows("roles.json")) {
            String name = RestoreTables.text(row.get("name"));
            UUID archivedId = RestoreTables.uuid(row.get("id"));
            if (Boolean.TRUE.equals(row.get("is_system")) || row.get("instance_id") == null) {
                jdbc.queryForList("SELECT id FROM roles WHERE instance_id IS NULL AND name = ?", UUID.class, name)
                        .forEach(id -> ctx.ids().put("roles", archivedId, id));
                tables.countSkipped();
                continue;
            }
            if (!admin) {
                tables.skip("Roles omitidos: solo un administrador puede restaurarlos");
                continue;
            }
            if (name == null || !name.matches("[A-Z][A-Z0-9_]{1,49}") || Role.isSystemRoleName(name)) {
                tables.skip("Roles omitidos: su nombre no es válido o está reservado");
                continue;
            }
            if (!Role.RoleScope.SITE.name().equals(row.get("scope"))) {
                row.put("scope", Role.RoleScope.GLOBAL.name());
            }
            if (row.get("description") == null) row.put("description", "");
            if (row.get("level") instanceof Number level) {
                row.put("level", Math.clamp(level.intValue(), 0, maxLevel));
            }
            UUID id = roles.row(row);
            if (id != null) ownRoles.add(id);
        }
        if (!admin) return tables.report(DESCRIPTOR.moduleId());

        // Los permisos de objetos, flujos y tableros nacen con ellos, que se restauran después: se adelantan para que los
        // roles los conserven, y al terminar el registro marca obsoletos los que no correspondan a nada
        Map<String, UUID> dynamic = new HashMap<>();
        RestoreTables.Import permissions = tables.into("permissions").naturalKey("name").createOnly();
        for (Map<String, Object> row : reader.readRows("permissions.json")) {
            String name = RestoreTables.text(row.get("name"));
            if (row.get("instance_id") == null || name == null || !name.matches("[a-z0-9_-]+(:[a-z0-9_-]+)+")
                    || PermissionNames.SUPER_ADMIN_ONLY.contains(name) || findPermission(ctx, name) != null) {
                continue;
            }
            row.put("resource", name.substring(0, name.indexOf(':')));
            row.put("action", name.substring(name.indexOf(':') + 1));
            row.put("origin", Permission.ORIGIN_DYNAMIC);
            dynamic.put(name, permissions.row(row));
        }

        for (Map<String, Object> row : reader.readRows("role-permissions.json")) {
            UUID role = ctx.ids().find("roles", RestoreTables.uuid(row.get("role_id")));
            String name = RestoreTables.text(row.get("permission_name"));
            if (role == null || name == null || (!superAdmin && !ownRoles.contains(role))) {
                tables.countSkipped();
                continue;
            }
            if (ownRoles.contains(role) && PermissionNames.SUPER_ADMIN_ONLY.contains(name)) {
                tables.skip("Permisos reservados a SUPER_ADMIN omitidos");
                continue;
            }
            UUID permission = findPermission(ctx, name);
            if (permission == null) permission = dynamic.get(name);
            if (permission == null) {
                tables.skip("Permiso no encontrado en esta instancia: " + name);
                continue;
            }
            if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM role_permissions "
                    + "WHERE role_id = ? AND permission_id = ?)", Boolean.class, role, permission))) {
                tables.countSkipped();
                continue;
            }
            tables.countCreated();
            if (!ctx.dryRun()) {
                jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?)", role, permission);
            }
        }
        return tables.report(DESCRIPTOR.moduleId());
    }

    private UUID findPermission(RestoreContext ctx, String name) {
        List<UUID> found = jdbc.queryForList("SELECT id FROM permissions WHERE name = ? "
                + "AND (instance_id = ? OR instance_id IS NULL) ORDER BY instance_id NULLS FIRST LIMIT 1",
                UUID.class, name, ctx.instanceId());
        return found.isEmpty() ? null : found.getFirst();
    }

    private static List<Map<String, Object>> normalizeRows(List<Map<String, Object>> rows) {
        return rows.stream().map(row -> {
            Map<String, Object> out = new LinkedHashMap<>();
            row.forEach((k, v) -> out.put(k, normalizeValue(v)));
            return out;
        }).toList();
    }

    private static Object normalizeValue(Object val) {
        if (val == null) return null;
        if (val instanceof UUID u) return u.toString();
        if (val instanceof Timestamp ts) return ts.toInstant().toString();
        if (val instanceof String || val instanceof Number || val instanceof Boolean) return val;
        return val.toString();
    }
}
