package io.blocktics.users.backup;

import io.blocktics.auth.domain.Role;
import io.blocktics.auth.domain.User;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.sql.Timestamp;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Contribuidor de respaldo de usuarios (ADR-0060).
 *
 * <p>Por política estricta de seguridad (ADR-0060 §3.2), exporta únicamente metadatos no sensibles
 * del perfil y asignaciones de roles; excluye completamente {@code password_hash}, secretos MFA,
 * sesiones activas y tokens personales.</p>
 */
@Component
public class UsersBackupContribution implements BackupContribution {

    private static final Set<String> RESTORED_COLUMNS = Set.of("id", "organization_id", "username", "email",
            "first_name", "last_name", "locale", "timezone", "status", "created_at");

    private static final BackupDescriptor DESCRIPTOR = new BackupDescriptor(
            "module-users",
            "Usuarios y Asignaciones de Roles (sin credenciales)",
            "1.0.0",
            30,
            Set.of(BackupScope.INSTANCE),
            Set.of(BackupCategory.DATA)
    );

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;

    public UsersBackupContribution(JdbcTemplate jdbc, PasswordEncoder passwordEncoder) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public BackupDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void exportData(BackupContext ctx, BackupWriter writer) throws IOException {
        UUID instanceId = ctx.instanceId();

        List<Map<String, Object>> users = jdbc.queryForList(
                "SELECT id, instance_id, organization_id, username, email, first_name, last_name, locale, timezone, status, " +
                        "mfa_enabled, created_at, updated_at FROM users WHERE instance_id = ? ORDER BY username",
                instanceId
        );
        try (BackupWriter.NdjsonRecordWriter ndjson = writer.openNdjson("users.ndjson")) {
            for (Map<String, Object> row : users) {
                ndjson.writeRecord(normalizeRow(row));
            }
        }
        writer.addWarning("Credenciales (password_hash), secretos MFA, sesiones y tokens API fueron excluidos por política de seguridad.");

        List<Map<String, Object>> userRoles = jdbc.queryForList(
                "SELECT ur.user_id, ur.role_id, r.name AS role_name " +
                        "FROM user_roles ur " +
                        "JOIN users u ON u.id = ur.user_id " +
                        "JOIN roles r ON r.id = ur.role_id " +
                        "WHERE u.instance_id = ? ORDER BY ur.user_id, r.name",
                instanceId
        );
        try (BackupWriter.NdjsonRecordWriter ndjson = writer.openNdjson("user-roles.ndjson")) {
            for (Map<String, Object> row : userRoles) {
                ndjson.writeRecord(normalizeRow(row));
            }
        }

        List<Map<String, Object>> siteRoles = jdbc.queryForList(
                "SELECT usr.user_id, usr.site_id, usr.role_id, r.name AS role_name " +
                        "FROM user_site_roles usr " +
                        "JOIN users u ON u.id = usr.user_id " +
                        "JOIN roles r ON r.id = usr.role_id " +
                        "WHERE u.instance_id = ? ORDER BY usr.user_id, usr.site_id, r.name",
                instanceId
        );
        try (BackupWriter.NdjsonRecordWriter ndjson = writer.openNdjson("user-site-roles.ndjson")) {
            for (Map<String, Object> row : siteRoles) {
                ndjson.writeRecord(normalizeRow(row));
            }
        }
    }

    /**
     * Repone las cuentas que faltan, sin contraseña ni MFA: un administrador debe asignarles una contraseña nueva.
     * Las que ya existen no se tocan, para no deshacer un cambio de permisos o una baja posteriores al respaldo.
     */
    @Override
    public RestoreReport restoreData(RestoreContext ctx, BackupReader reader) throws IOException {
        RestoreTables tables = new RestoreTables(jdbc, ctx);
        if (!tables.actorIsAdmin()) {
            reader.forEachRow("users.ndjson", row -> tables.skip("Usuarios omitidos: solo un administrador puede restaurarlos"));
            return tables.report(DESCRIPTOR.moduleId());
        }
        boolean superAdmin = tables.actorIsSuperAdmin();
        String unusablePassword = passwordEncoder.encode(UUID.randomUUID().toString() + UUID.randomUUID());

        RestoreTables.Import users = tables.into("users").naturalKey("username").createOnly()
                .optionalReference("organization_id", "organizations");
        reader.forEachRow("users.ndjson", source -> {
            Map<String, Object> row = new LinkedHashMap<>(source);
            row.keySet().retainAll(RESTORED_COLUMNS);   // nunca credenciales, aunque el archivo las traiga
            row.put("password_hash", unusablePassword);
            if (Arrays.stream(User.UserStatus.values()).noneMatch(s -> s.name().equals(row.get("status")))) {
                row.put("status", User.UserStatus.INACTIVE.name());
            }
            UUID id = users.row(row);
            if (id != null && ctx.ids().wasCreated(id)) {
                tables.warn("Usuarios creados sin contraseña: asígneles una nueva para que puedan entrar");
            }
        });

        reader.forEachRow("user-roles.ndjson", row -> {
            UUID user = tables.resolve("users", RestoreTables.uuid(row.get("user_id")));
            if (user == null || !ctx.ids().wasCreated(user)) {
                tables.countSkipped();
                return;
            }
            UUID role = grantableRole(ctx, tables, row, superAdmin);
            if (role == null) return;
            tables.countCreated();
            if (!ctx.dryRun()) {
                jdbc.update("INSERT INTO user_roles (user_id, role_id) VALUES (?, ?) ON CONFLICT DO NOTHING", user, role);
            }
        });

        reader.forEachRow("user-site-roles.ndjson", row -> {
            UUID user = tables.resolve("users", RestoreTables.uuid(row.get("user_id")));
            UUID site = tables.resolve("sites", RestoreTables.uuid(row.get("site_id")));
            if (user == null || site == null || !(ctx.ids().wasCreated(user) || ctx.ids().wasCreated(site))) {
                tables.countSkipped();
                return;
            }
            UUID role = grantableRole(ctx, tables, row, superAdmin);
            if (role == null) return;
            if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM user_site_roles "
                    + "WHERE user_id = ? AND site_id = ? AND role_id = ?)", Boolean.class, user, site, role))) {
                tables.countSkipped();
                return;
            }
            tables.countCreated();
            if (!ctx.dryRun()) {
                jdbc.update("INSERT INTO user_site_roles (id, instance_id, user_id, site_id, role_id) "
                        + "VALUES (gen_random_uuid(), ?, ?, ?, ?)", ctx.instanceId(), user, site, role);
            }
        });
        return tables.report(DESCRIPTOR.moduleId());
    }

    private UUID grantableRole(RestoreContext ctx, RestoreTables tables, Map<String, Object> row, boolean superAdmin) {
        UUID role = tables.resolve("roles", RestoreTables.uuid(row.get("role_id")));
        if (role == null) {
            tables.skip("Asignaciones de rol omitidas: el rol no existe en esta instancia");
            return null;
        }
        List<String> name = jdbc.queryForList("SELECT name FROM roles WHERE id = ?", String.class, role);
        if (!superAdmin && !name.isEmpty() && Role.isSuperAdminName(name.getFirst())) {
            tables.skip("Asignaciones de SUPER_ADMIN omitidas: solo puede concederlo otro SUPER_ADMIN");
            return null;
        }
        return role;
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
