package io.blocktics.core.smoke;

import org.springframework.mock.web.MockMultipartFile;
import io.blocktics.auth.domain.Instance;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.InstanceRepository;
import io.blocktics.auth.repository.RoleRepository;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.auth.service.TokenBlacklistService;
import io.blocktics.apps.cms.widget.PageWidgetCatalog;
import io.blocktics.backup.archive.BackupArchiveBuilder;
import io.blocktics.backup.crypto.BackupCrypto;
import io.blocktics.backup.domain.BackupPolicy;
import io.blocktics.backup.domain.BackupSnapshot;
import io.blocktics.backup.repository.BackupPolicyRepository;
import io.blocktics.backup.repository.BackupSnapshotRepository;
import io.blocktics.backup.service.BackupOrchestratorService;
import io.blocktics.backup.service.BackupRequestDto;
import io.blocktics.backup.service.BackupRestoreService;
import io.blocktics.backup.service.BackupScheduler;
import io.blocktics.backup.service.RestoreSummaryDto;
import io.blocktics.objects.domain.ObjectDefinition;
import io.blocktics.objects.domain.ObjectRelationship;
import io.blocktics.objects.service.ObjectDefinitionService;
import io.blocktics.platform.backup.BackupCategory;
import io.blocktics.platform.backup.BackupContext;
import io.blocktics.platform.backup.BackupDescriptor;
import io.blocktics.platform.backup.BackupScope;
import io.blocktics.platform.backup.BackupWriter;
import io.blocktics.platform.plugin.PluginRuntime;
import io.blocktics.platform.storage.MediaStorage;
import io.blocktics.platform.widget.PageWidgetDefinition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.FileSystemUtils;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import smoketest.plugin.SmokeGreetingServicePlugin;
import smoketest.plugin.SmokeGreetingWidgetPlugin;
import smoketest.plugin.SmokeHotRestPlugin;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;


import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Collectors;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Red de seguridad de la migración a Spring Boot 4 (docs/development/SPRING_BOOT_4_MIGRATION.md, Fase 0).
 *
 * <p>Arranca el contexto completo de {@code blocktics-core} contra PostgreSQL y Redis reales
 * (Testcontainers) y recorre lo que más cambia entre Boot 3.5 y 4.x: Flyway, Hibernate + JSONB
 * (serialización Jackson), Spring Security (form login, CSRF, cadenas), Thymeleaf y Redis.
 * Se omite automáticamente cuando Docker no está disponible.</p>
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
    "jwt.allow-ephemeral-key=true",
    "jwt.active-kid=smoke-key-01",
    "blocktics.boot.async-post-boot=false",
    "blocktics.marketplace.enabled=false",
    "blocktics.media.storage=disk",
    "blocktics.backup.key=clave-de-respaldos-solo-para-este-test",
    // Igual que application-dev.yml: sin esto el SUPER_ADMIN del test debe configurar TOTP antes de
    // ver el panel (RULE-AUTH-003). El MFA tiene sus propios tests en module-auth.
    "blocktics.security.mfa.force-admin-mfa=false"
})
@AutoConfigureMockMvc
class PlatformSmokeIntegrationTest {

    static final String ADMIN_USERNAME = "smokeadmin";
    // Solo para este contenedor efímero; cumple RULE-PASS-001..005.
    static final String ADMIN_PASSWORD = "Smoke-Test#2026-Bt";

    // Contenedores iniciados una vez por JVM: el contexto de Spring se cachea entre clases de test,
    // así que deben vivir lo mismo que él (patrón singleton de Testcontainers).
    static final PostgreSQLContainer POSTGRES =
        new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));
    static final GenericContainer<?> REDIS =
        new GenericContainer<>(DockerImageName.parse("redis:8-alpine"))
            .withExposedPorts(6379)
            .withCommand("redis-server", "--appendonly", "no");

    @DynamicPropertySource
    static void containerProperties(DynamicPropertyRegistry registry) {
        POSTGRES.start();
        REDIS.start();
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("blocktics.plugins.dir", () -> tempDir("bt-smoke-plugins"));
        registry.add("blocktics.media.dir", () -> tempDir("bt-smoke-media"));
    }

    @Autowired MockMvc mockMvc;
    @Autowired InstanceRepository instanceRepository;
    @Autowired RoleRepository roleRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired UserRepository userRepository;
    @Autowired TokenBlacklistService tokenBlacklistService;
    @Autowired StringRedisTemplate stringRedisTemplate;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired ObjectMapper objectMapper;
    @Autowired TransactionTemplate transactionTemplate;
    @Autowired PluginRuntime pluginRuntime;
    @Autowired PageWidgetCatalog pageWidgetCatalog;
    @Autowired BackupScheduler backupScheduler;
    @Autowired MediaStorage mediaStorage;
    @Autowired ObjectDefinitionService objectDefinitionService;
    @Autowired BackupOrchestratorService backupOrchestrator;
    @Autowired BackupRestoreService backupRestoreService;
    @Autowired BackupPolicyRepository backupPolicyRepository;
    @Autowired BackupSnapshotRepository backupSnapshotRepository;

    /**
     * Crea un SUPER_ADMIN propio del test. No usa el asistente /setup: las migraciones V11/V13
     * siembran una instancia ACTIVA ("localhost"), así que en una base limpia el setup ya se da por hecho.
     */
    @BeforeEach
    void ensureSmokeAdminExists() {
        transactionTemplate.executeWithoutResult(tx -> {
            if (userRepository.findByUsername(ADMIN_USERNAME).isPresent()) {
                return;
            }
            Instance instance = instanceRepository.findByDomain("localhost").orElseThrow();
            User admin = new User();
            admin.setUsername(ADMIN_USERNAME);
            admin.setEmail("smoke-admin@example.test");
            admin.setPasswordHash(passwordEncoder.encode(ADMIN_PASSWORD));
            admin.setFirstName("Smoke");
            admin.setLastName("Admin");
            admin.setStatus(User.UserStatus.ACTIVE);
            admin.setInstance(instance);
            admin.setLocale("es-CO");
            admin.setTimezone("America/Bogota");
            admin.setRoles(List.of(roleRepository.findByNameAndInstanceIdIsNull("SUPER_ADMIN").orElseThrow()));
            userRepository.save(admin);
        });
    }

    @Test
    void defaultAccountsAreDeactivatedOutsideDevelopment() {
        assertThat(userRepository.findByUsernameIn(List.of("admin", "superadmin", "editor", "viewer", "guest")))
            .hasSize(5)
            .allMatch(user -> user.getStatus() == User.UserStatus.INACTIVE);
        assertThat(userRepository.findActiveByRoleNames(List.of("SUPER_ADMIN")))
            .extracting(User::getUsername).containsExactly(ADMIN_USERNAME);
    }

    /** Contra la base real: con repositorios simulados no se ven ni el control de versiones de JPA ni el SQL erróneo. */
    @Test
    void scheduledBackupCompletesAndRestoresWhatWasDeleted() throws Exception {
        UUID instanceId = instanceRepository.findByDomain("localhost").orElseThrow().getId();
        UUID actorId = userRepository.findByUsername(ADMIN_USERNAME).orElseThrow().getId();
        jdbcTemplate.update("INSERT INTO roles (instance_id, name, description) VALUES (?, 'SMOKE_BACKUP', 'Rol de prueba')", instanceId);
        jdbcTemplate.update("INSERT INTO wf_definitions (instance_id, name, slug) VALUES (?, 'Smoke', 'smoke-backup')", instanceId);
        BackupPolicy policy = new BackupPolicy();
        policy.setInstanceId(instanceId);
        policy.setEnabled(true);
        policy.setIncludeMedia(true);
        policy = backupPolicyRepository.save(policy);
        try {
            backupScheduler.runScheduledBackups();

            List<BackupSnapshot> snapshots = backupSnapshotRepository.findTop50ByInstanceIdOrderByCreatedAtDesc(instanceId);
            assertThat(snapshots).hasSize(1);
            assertCompleted(snapshots.getFirst());
            assertThat(backupPolicyRepository.findById(policy.getId()).orElseThrow().getLastRunAt()).isNotNull();

            deleteBackupFixtures(instanceId);
            byte[] file = backupOrchestrator.downloadSnapshot(snapshots.getFirst().getId(), instanceId, actorId, null).data();
            RestoreSummaryDto preview = backupRestoreService.stageAndDryRun(instanceId, null, file, null, true, actorId, null);
            assertThat(preview.hasErrors()).isFalse();
            assertThat(backupFixtures(instanceId)).as("la simulación no escribe").isZero();
            RestoreSummaryDto restored = backupRestoreService.executeStagedRestore(
                preview.stagingToken(), instanceId, actorId, true, null, null);
            assertThat(restored.hasErrors()).isFalse();
            assertThat(backupFixtures(instanceId)).isEqualTo(2);

            assertCompleted(backupOrchestrator.runBackupSync(new BackupRequestDto(instanceId, UUID.randomUUID(),
                BackupScope.SITE, Set.of(BackupCategory.CONFIG, BackupCategory.DATA), Set.of(), true,
                BackupSnapshot.KEY_MODE_INSTANCE_KEY, null, actorId, null), null));
        } finally {
            backupPolicyRepository.deleteById(policy.getId());
            deleteBackupFixtures(instanceId);
        }
    }

    /** Tablas que el respaldo debe devolver tal como estaban, en orden de borrado. */
    private static final List<String> RESTORED_TABLES = List.of("wf_step_logs", "wf_instances", "wf_steps", "wf_definitions",
        "content_translations", "contents", "page_translations", "pages", "cms_media", "object_relationships",
        "object_definitions", "dashboards", "cms_navigation_menus", "content_templates", "content_structures",
        "templates", "page_types", "user_site_roles", "themes", "sites", "users", "roles", "organizations");

    @Test
    void restoreRecoversSitesContentsObjectsUsersAndWorkflows() throws Exception {
        UUID superAdmin = userRepository.findByUsername(ADMIN_USERNAME).orElseThrow().getId();
        UUID source = newInstance("origen");
        UUID other = newInstance("destino");
        String mediaKey = restoreFixtures(source);
        Map<String, String> before = tableContents(source);
        String recordsBefore = objectRecords(source);
        assertThat(before.values()).as("cada tabla tiene algo que recuperar").doesNotContainNull();
        // Los respaldos antiguos traen plantillas de página: no deben volver (RULE-PAGE-004)
        insert("templates (instance_id, name, code, type, content) VALUES (?, 'Vieja', 'vieja', 'PAGE', '{}')", source);

        BackupSnapshot snapshot = backupOrchestrator.runBackupSync(new BackupRequestDto(source, null, BackupScope.INSTANCE,
            Set.of(BackupCategory.CONFIG, BackupCategory.DATA, BackupCategory.MEDIA), Set.of(), true,
            BackupSnapshot.KEY_MODE_INSTANCE_KEY, null, superAdmin, null), null);
        assertCompleted(snapshot);
        byte[] file = backupOrchestrator.downloadSnapshot(snapshot.getId(), source, superAdmin, null).data();

        // 1. Se pierde todo y vuelve igual, incluidos los archivos y las tablas físicas de los objetos
        wipe(source);
        mediaStorage.delete(mediaKey);
        RestoreSummaryDto preview = backupRestoreService.stageAndDryRun(source, null, file, null, true, superAdmin, null);
        assertThat(tableContents(source).values()).as("la simulación no escribe").containsOnlyNulls();
        RestoreSummaryDto restored = backupRestoreService.executeStagedRestore(
            preview.stagingToken(), source, superAdmin, false, null, null);
        assertThat(restored.totalCreated()).isEqualTo(preview.totalCreated());
        assertThat(tableContents(source)).isEqualTo(before);
        assertThat(objectRecords(source)).isEqualTo(recordsBefore);
        assertThat(mediaStorage.get(mediaKey).orElseThrow().data()).isEqualTo(PNG);
        String hash = jdbcTemplate.queryForObject(
            "SELECT password_hash FROM users WHERE instance_id = ? AND username = 'ana'", String.class, source);
        assertThat(passwordEncoder.matches(ADMIN_PASSWORD, hash)).as("la contraseña no se recupera").isFalse();
        assertThat(rolesOf(source, "ana")).containsExactlyInAnyOrder("SUPER_ADMIN", "REDACTOR");
        assertThat(jdbcTemplate.queryForList("SELECT p.name FROM role_permissions rp JOIN permissions p ON p.id = rp.permission_id "
            + "JOIN roles r ON r.id = rp.role_id WHERE r.instance_id = ? AND NOT p.deprecated", String.class, source))
            .containsExactly("objects:autor:read");

        // 2. Repetirla no duplica nada, y devuelve a su estado lo que cambió después
        jdbcTemplate.update("UPDATE pages SET title = 'Cambiada' WHERE instance_id = ?", source);
        RestoreSummaryDto again = restore(source, file, superAdmin);
        assertThat(again.totalCreated()).isZero();
        assertThat(tableContents(source)).isEqualTo(before);

        // 3. En otra instancia de la misma plataforma: copia independiente, sin tocar la original
        for (int i = 0; i < 2; i++) {
            RestoreSummaryDto copy = restore(other, file, superAdmin);
            assertThat(copy.totalCreated() == 0).as("vuelta %s", i).isEqualTo(i == 1);
        }
        assertThat(tableContents(source)).isEqualTo(before);
        assertThat(objectRecords(source)).isEqualTo(recordsBefore);
        for (String table : RESTORED_TABLES) {
            assertThat(rows(table, other)).as(table).isEqualTo(rows(table, source));
        }
        assertThat(jdbcTemplate.queryForObject("SELECT string_agg(to_jsonb(t)::text, '') FROM pages t WHERE instance_id = ?",
            String.class, other)).doesNotContain(source.toString());
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM pages p JOIN sites s ON s.id = p.site_id "
            + "WHERE p.instance_id = ? AND s.instance_id <> p.instance_id", Integer.class, other)).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT domain FROM sites WHERE instance_id = ?", String.class, other))
            .as("el dominio sigue siendo del sitio original").isNull();
        String copiedKey = jdbcTemplate.queryForObject("SELECT storage_path FROM cms_media WHERE instance_id = ?", String.class, other);
        assertThat(copiedKey).startsWith(other + "/");
        assertThat(mediaStorage.get(copiedKey).orElseThrow().data()).isEqualTo(PNG);

        // 4. Nadie obtiene con un respaldo lo que no puede conceder
        UUID admin = userWithRole(source, "jefe", "ADMIN");
        UUID delegate = userWithRole(source, "delegado", "VIEWER");
        jdbcTemplate.update("DELETE FROM users WHERE instance_id = ? AND username = 'ana'", source);
        restore(source, file, delegate);
        assertThat(rolesOf(source, "ana")).isEmpty();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM users WHERE instance_id = ? AND username = 'ana'",
            Integer.class, source)).isZero();
        restore(source, file, admin);
        assertThat(rolesOf(source, "ana")).containsExactly("REDACTOR");

        for (UUID instanceId : List.of(source, other)) {
            wipe(instanceId);
            jdbcTemplate.update("DELETE FROM instances WHERE id = ?", instanceId);
        }
    }

    /** El archivo lo sube quien restaura: su contenido no puede dar más de lo que esa persona ya puede hacer. */
    @Test
    void craftedBackupCannotEscalateNorTouchOtherInstances() throws Exception {
        UUID victim = newInstance("victima");
        UUID attacker = newInstance("atacante");
        try {
            UUID victimOrg = insert("organizations (instance_id, name, code) VALUES (?, 'Org', 'org')", victim);
            UUID admin = userWithRole(attacker, "jefe", "ADMIN");
            UUID role = UUID.randomUUID();
            UUID viewer = jdbcTemplate.queryForObject("SELECT id FROM roles WHERE name = 'VIEWER' AND instance_id IS NULL", UUID.class);
            String victimFile = victim + "/2026/12/" + UUID.randomUUID() + ".png";

            BackupContext ctx = new BackupContext(attacker, null, BackupScope.INSTANCE,
                Set.of(BackupCategory.CONFIG, BackupCategory.DATA), false, 1024, Instant.now(), admin);
            BackupArchiveBuilder builder = new BackupArchiveBuilder(objectMapper, UUID.randomUUID(), "2.0.0", ctx);
            craftModule(builder, "module-permissions", Map.of(
                "roles.json", List.of(
                    Map.of("id", UUID.randomUUID(), "instance_id", attacker, "name", "SUPER_ADMIN", "level", 100),
                    Map.of("id", role, "instance_id", attacker, "name", "PROPIO", "level", 100),
                    Map.of("id", viewer, "name", "VIEWER", "is_system", true)),
                "role-permissions.json", List.of(
                    Map.of("role_id", role, "permission_name", "system:admin"),
                    Map.of("role_id", viewer, "permission_name", "backup:snapshots:restore"))), Map.of());
            craftModule(builder, "module-objects", Map.of("object-definitions.json", List.of(
                Map.of("id", UUID.randomUUID(), "name", "Robo", "plural_name", "Robos", "code", "robo",
                    "table_name", "users", "status", "PUBLISHED", "fields", "[]"))), Map.of());
            craftModule(builder, "app-cms", Map.of("organizations.json", List.of(
                    Map.of("id", victimOrg, "instance_id", victim, "name", "Robada", "code", "robada"))),
                Map.of("media-metadata.ndjson", List.of(Map.of("id", UUID.randomUUID(), "file_name", "x.png",
                    "storage_path", victimFile, "url", "/cms/media/" + victimFile))));
            byte[] file = BackupCrypto.encrypt(builder.buildZip(), "clave-del-atacante".toCharArray(), BackupCrypto.KeyMode.PASSPHRASE);

            RestoreSummaryDto preview = backupRestoreService.stageAndDryRun(
                attacker, null, file, "clave-del-atacante".toCharArray(), true, admin, null);
            backupRestoreService.executeStagedRestore(preview.stagingToken(), attacker, admin, false, null, null);

            assertThat(jdbcTemplate.queryForList("SELECT name || level FROM roles WHERE instance_id = ?", String.class, attacker))
                .containsExactly("PROPIO79");
            assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM role_permissions rp JOIN roles r ON r.id = rp.role_id "
                + "WHERE r.instance_id = ?", Integer.class, attacker)).isZero();
            assertThat(jdbcTemplate.queryForList("SELECT p.name FROM role_permissions rp JOIN permissions p ON p.id = rp.permission_id "
                + "WHERE rp.role_id = ?", String.class, viewer))
                .as("el archivo no cambia un rol común a todas las instancias").isNotEmpty().doesNotContain("backup:snapshots:restore");
            assertThat(jdbcTemplate.queryForObject("SELECT table_name FROM object_definitions WHERE instance_id = ?",
                String.class, attacker)).startsWith("obj_" + attacker.toString().substring(0, 8) + "_");
            assertThat(jdbcTemplate.queryForObject("SELECT name FROM organizations WHERE id = ?", String.class, victimOrg)).isEqualTo("Org");
            assertThat(rows("organizations", attacker)).isEqualTo(1);
            assertThat(rows("cms_media", attacker)).isZero();

            // El panel muestra los avisos, no solo cuántos son
            MvcResult page = mockMvc.perform(get("/admin/backups").session(loginAdmin()).flashAttr("restoreSummary", preview))
                .andExpect(status().isOk()).andReturn();
            assertThat(page.getResponse().getContentAsString()).contains("su nombre no es válido o está reservado");
        } finally {
            for (UUID instanceId : List.of(victim, attacker)) {
                wipe(instanceId);
                jdbcTemplate.update("DELETE FROM instances WHERE id = ?", instanceId);
            }
        }
    }

    private static void craftModule(BackupArchiveBuilder builder, String moduleId, Map<String, List<Map<String, ?>>> json,
                                    Map<String, List<Map<String, ?>>> ndjson) throws IOException {
        BackupArchiveBuilder.ModuleWriterScope writer = builder.openModuleScope(new BackupDescriptor(moduleId, moduleId, "1.0.0", 1,
            Set.of(BackupScope.INSTANCE), Set.of(BackupCategory.CONFIG, BackupCategory.DATA)));
        for (var entry : json.entrySet()) {
            writer.writeJson(entry.getKey(), entry.getValue());
        }
        for (var entry : ndjson.entrySet()) {
            try (BackupWriter.NdjsonRecordWriter records = writer.openNdjson(entry.getKey())) {
                for (Map<String, ?> row : entry.getValue()) records.writeRecord(row);
            }
        }
        writer.commit();
    }

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4, 5, 6, 7, 8};

    private RestoreSummaryDto restore(UUID instanceId, byte[] file, UUID actorId) throws IOException {
        RestoreSummaryDto preview = backupRestoreService.stageAndDryRun(instanceId, null, file, null, true, actorId, null);
        RestoreSummaryDto result = backupRestoreService.executeStagedRestore(
            preview.stagingToken(), instanceId, actorId, false, null, null);
        assertThat(result.hasErrors()).isFalse();
        assertThat(result.totalCreated()).as("la simulación anticipa el resultado").isEqualTo(preview.totalCreated());
        return result;
    }

    private UUID newInstance(String name) {
        return jdbcTemplate.queryForObject("INSERT INTO instances (name, domain) VALUES (?, ?) RETURNING id",
            UUID.class, name, name + ".smoke.test");
    }

    private UUID insert(String sql, Object... args) {
        return jdbcTemplate.queryForObject("INSERT INTO " + sql + " RETURNING id", UUID.class, args);
    }

    private UUID userWithRole(UUID instanceId, String username, String role) {
        UUID user = insert("users (instance_id, username, email, password_hash) VALUES (?, ?, ?, ?)",
            instanceId, username, username + "@smoke.test", passwordEncoder.encode(ADMIN_PASSWORD));
        jdbcTemplate.update("INSERT INTO user_roles (user_id, role_id) SELECT ?, id FROM roles "
            + "WHERE name = ? AND (instance_id = ? OR instance_id IS NULL)", user, role, instanceId);
        return user;
    }

    private List<String> rolesOf(UUID instanceId, String username) {
        return jdbcTemplate.queryForList("SELECT r.name FROM user_roles ur JOIN roles r ON r.id = ur.role_id "
            + "JOIN users u ON u.id = ur.user_id WHERE u.instance_id = ? AND u.username = ?", String.class, instanceId, username);
    }

    /** Una fila al menos de cada tabla, con las referencias que complican la restauración. Devuelve la clave del archivo. */
    private String restoreFixtures(UUID i) {
        UUID org = insert("organizations (instance_id, name, code) VALUES (?, 'Org', 'org')", i);
        UUID theme = insert("themes (instance_id, organization_id, name, code, css_variables) VALUES (?, ?, 'Tema', 'tema', '{\"a\":1}')", i, org);
        UUID site = insert("sites (instance_id, organization_id, name, code, domain, theme_id, config) "
            + "VALUES (?, ?, 'Sitio', 'sitio', 'sitio.smoke.test', ?, '{\"x\":[1,2]}')", i, org, theme);
        UUID ownType = insert("page_types (instance_id, code, name) VALUES (?, 'PROPIO', 'Propio')", i);
        UUID globalType = jdbcTemplate.queryForObject("SELECT id FROM page_types WHERE instance_id IS NULL AND code = 'CONTENT'", UUID.class);
        UUID structure = insert("content_structures (instance_id, name, code, fields) VALUES (?, 'Nota', 'nota', '[]')", i);
        UUID template = insert("content_templates (instance_id, structure_id, name, code, template_body) VALUES (?, ?, 'T', 't', '<p/>')", i, structure);
        insert("templates (instance_id, site_id, name, code, type, content) VALUES (?, ?, 'P', 'p', 'SITE', '{}')", i, site);
        insert("cms_navigation_menus (instance_id, site_id, code, name) VALUES (?, ?, 'main', 'Main')", i, site);
        insert("dashboards (instance_id, code, name) VALUES (?, 'ventas', 'Ventas')", i);

        insert("roles (instance_id, name, description, level) VALUES (?, 'REDACTOR', 'Rol propio', 30)", i);
        UUID ana = userWithRole(i, "ana", "REDACTOR");
        jdbcTemplate.update("INSERT INTO user_roles (user_id, role_id) SELECT ?, id FROM roles WHERE name = 'SUPER_ADMIN' AND instance_id IS NULL", ana);
        jdbcTemplate.update("INSERT INTO user_site_roles (instance_id, user_id, site_id, role_id) "
            + "SELECT ?, ?, ?, id FROM roles WHERE name = 'SITE_EDITOR'", i, ana, site);

        String key = i + "/2026/12/" + UUID.randomUUID() + ".png";
        mediaStorage.put(key, PNG, "image/png");
        insert("cms_media (instance_id, site_id, file_name, storage_path, url, mime_type, size_bytes, media_type) "
            + "VALUES (?, ?, 'logo.png', ?, ?, 'image/png', ?, 'IMAGE')", i, site, key, "/cms/media/" + key, PNG.length);

        // El id de la madre es mayor que el de la hija: no depende del orden de las filas
        UUID parent = insert("pages (instance_id, site_id, page_type_id, title, slug, author_id, layout_data) VALUES (?, ?, ?, 'Zeta', 'zeta', ?, ?)",
            i, site, globalType, ana, "{\"img\":\"/cms/media/" + key + "\"}");
        UUID page = insert("pages (instance_id, site_id, page_type_id, parent_page_id, title, slug) VALUES (?, ?, ?, ?, 'Alfa', 'alfa')",
            i, site, ownType, parent);
        insert("page_translations (instance_id, page_id, locale, title) VALUES (?, ?, 'en', 'Alpha')", i, page);
        UUID content = insert("contents (instance_id, site_id, page_id, structure_id, template_id, title, slug, body, author_id, data) "
            + "VALUES (?, ?, ?, ?, ?, 'Nota', 'nota', 'ñandú', ?, '{\"k\":\"v\"}')", i, site, page, structure, template, ana);
        insert("content_translations (instance_id, content_id, locale, title) VALUES (?, ?, 'en', 'Note')", i, content);

        UUID workflow = insert("wf_definitions (instance_id, site_id, name, slug) VALUES (?, ?, 'Alta', 'alta')", i, site);
        insert("wf_steps (workflow_id, step_key, title) VALUES (?, 'inicio', 'Inicio')", workflow);
        UUID run = insert("wf_instances (instance_id, workflow_id, user_id, current_step_key) VALUES (?, ?, ?, 'inicio')", i, workflow, ana);
        insert("wf_step_logs (instance_id, workflow_instance_id, step_key) VALUES (?, ?, 'inicio')", i, run);

        ObjectDefinition author = object(i, "autor", "[{\"name\":\"nombre\",\"label\":\"Nombre\",\"type\":\"text\"}]");
        ObjectDefinition book = object(i, "aalibro", "[{\"name\":\"precio\",\"label\":\"Precio\",\"type\":\"number\"},"
            + "{\"name\":\"salida\",\"label\":\"Salida\",\"type\":\"date\"}]");
        ObjectRelationship wrote = objectDefinitionService.addRelationshipInInstance(
            i, author.getId(), book.getId(), "libros", "Libros", ObjectRelationship.RelationshipType.ONE_TO_MANY);
        ObjectRelationship likes = objectDefinitionService.addRelationshipInInstance(
            i, author.getId(), book.getId(), "favoritos", "Favoritos", ObjectRelationship.RelationshipType.MANY_TO_MANY);
        UUID authorRow = insert(author.getTableName() + " (instance_id, nombre) VALUES (?, 'Gabo')", i);
        UUID bookRow = insert(book.getTableName() + " (instance_id, site_id, precio, salida, " + wrote.getFkColumnName()
            + ") VALUES (?, ?, 12.5, '1967-05-30', ?)", i, site, authorRow);
        jdbcTemplate.update("INSERT INTO " + likes.getJoinTableName() + " (source_id, target_id) VALUES (?, ?)", authorRow, bookRow);
        jdbcTemplate.update("INSERT INTO role_permissions (role_id, permission_id) SELECT r.id, p.id FROM roles r, permissions p "
            + "WHERE r.instance_id = ? AND p.instance_id = ? AND p.name = 'objects:autor:read'", i, i);
        return key;
    }

    private ObjectDefinition object(UUID instanceId, String code, String fields) {
        ObjectDefinition form = new ObjectDefinition();
        form.setCode(code);
        form.setName(code);
        form.setPluralName(code + "s");
        ObjectDefinition created = objectDefinitionService.createInInstance(instanceId, form, fields);
        return objectDefinitionService.publishInInstance(instanceId, created.getId());
    }

    private static String ofInstance(String table) {
        return table.equals("wf_steps") ? "workflow_id IN (SELECT id FROM wf_definitions WHERE instance_id = ?)" : "instance_id = ?";
    }

    private Map<String, String> tableContents(UUID instanceId) {
        Map<String, String> contents = new LinkedHashMap<>();
        for (String table : RESTORED_TABLES) {
            contents.put(table, jdbcTemplate.queryForObject("SELECT jsonb_agg(to_jsonb(t) - 'updated_at' - 'version' - 'password_hash' "
                + "- 'last_login_at' ORDER BY id)::text FROM " + table + " t WHERE " + ofInstance(table), String.class, instanceId));
        }
        contents.replace("user_site_roles", rows("user_site_roles", instanceId) == 0 ? null : "1");   // su id no se respalda
        return contents;
    }

    private int rows(String table, UUID instanceId) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE " + ofInstance(table), Integer.class, instanceId);
    }

    private List<String> objectTables(UUID instanceId) {
        return jdbcTemplate.queryForList("SELECT join_table_name FROM object_relationships WHERE instance_id = ? AND join_table_name IS NOT NULL "
            + "UNION ALL SELECT table_name FROM object_definitions WHERE instance_id = ?", String.class, instanceId, instanceId);
    }

    private String objectRecords(UUID instanceId) {
        return objectTables(instanceId).stream().sorted().map(table -> table + jdbcTemplate.queryForObject(
            "SELECT jsonb_agg(to_jsonb(t) - 'updated_at')::text FROM " + table + " t", String.class)).collect(Collectors.joining());
    }

    private void wipe(UUID instanceId) {
        objectTables(instanceId).forEach(table -> jdbcTemplate.execute("DROP TABLE " + table + " CASCADE"));
        jdbcTemplate.update("DELETE FROM permissions WHERE instance_id = ?", instanceId);
        RESTORED_TABLES.forEach(table -> jdbcTemplate.update("DELETE FROM " + table + " WHERE " + ofInstance(table), instanceId));
    }

    private static void assertCompleted(BackupSnapshot snapshot) {
        assertThat(snapshot.getErrorMessage()).isNull();
        assertThat(snapshot.getStatus()).isEqualTo(BackupSnapshot.STATUS_COMPLETED);
    }

    private int backupFixtures(UUID instanceId) {
        return jdbcTemplate.queryForObject("SELECT (SELECT COUNT(*) FROM roles WHERE instance_id = ? AND name = 'SMOKE_BACKUP')"
            + " + (SELECT COUNT(*) FROM wf_definitions WHERE instance_id = ? AND slug = 'smoke-backup')", Integer.class, instanceId, instanceId);
    }

    private void deleteBackupFixtures(UUID instanceId) {
        jdbcTemplate.update("DELETE FROM roles WHERE instance_id = ? AND name = 'SMOKE_BACKUP'", instanceId);
        jdbcTemplate.update("DELETE FROM wf_definitions WHERE instance_id = ? AND slug = 'smoke-backup'", instanceId);
    }

    /** Una excepción a mitad de plantilla deja un 200 con el HTML cortado: hay que mirar el final, no solo el estado. */
    @Test
    void publicSubpagesAndStandaloneContentsRenderToTheEnd() throws Exception {
        UUID instance = newInstance("paginas");
        try {
            UUID org = insert("organizations (instance_id, name, code) VALUES (?, 'Org', 'org-paginas')", instance);
            UUID site = insert("sites (instance_id, organization_id, name, code) VALUES (?, ?, 'Paginas', 'smoke-paginas')", instance, org);
            UUID author = userWithRole(instance, "autor-paginas", "EDITOR");
            UUID publicParent = publishedPage(instance, site, null, "Madre visible", "madre", true);
            UUID privateParent = publishedPage(instance, site, null, "Madre reservada", "reservada", false);
            publishedPage(instance, site, publicParent, "Hija", "hija", true);
            publishedPage(instance, site, privateParent, "Hija de reservada", "hija-de-reservada", true);
            insert("contents (instance_id, site_id, title, slug, body, status, author_id) "
                + "VALUES (?, ?, 'Aviso', 'aviso', '<p>Texto del aviso</p>', 'PUBLISHED', ?)", instance, site, author);

            assertThat(completePage("/public/smoke-paginas/hija"))
                .contains("Volver a", "Madre visible", "href=\"/public/smoke-paginas/madre\"");
            for (String layout : List.of("columns-3", "cta-band", "minimal-bar", "centered")) {
                jdbcTemplate.update("UPDATE sites SET config = jsonb_build_object('theme', jsonb_build_object('footerLayout', ?::text)) "
                    + "WHERE id = ?", layout, site);
                assertThat(completePage("/public/smoke-paginas/hija")).as(layout)
                    .containsOnlyOnce("href=\"https://www.blocktics.org\" target=\"_blank\" rel=\"noopener nofollow\"")
                    .containsOnlyOnce("<meta name=\"generator\" content=\"BlockTics (https://www.blocktics.org)\">");
            }
            // RULE-THEME-002: sin faviconUrl no hay etiqueta; con él, la dirección lleva versión
            assertThat(completePage("/public/smoke-paginas/hija")).doesNotContain("rel=\"icon\"");
            jdbcTemplate.update("UPDATE sites SET config = jsonb_build_object('theme', jsonb_build_object('faviconUrl', "
                + "'/images/brand/favicon.svg')) WHERE id = ?", site);
            assertThat(completePage("/public/smoke-paginas/hija"))
                .containsPattern("<link rel=\"icon\" href=\"/images/brand/favicon\\.svg\\?v=[0-9a-f]{8}\">");
            assertThat(completePage("/public/smoke-paginas/hija-de-reservada"))
                .as("un visitante anónimo no ve la página privada").doesNotContain("Madre reservada");
            assertThat(completePage("/public/smoke-paginas/aviso")).contains("Texto del aviso");

            // RULE-PAGE-003: columna dividida en filas, una de ellas con dos columnas
            UUID notice = jdbcTemplate.queryForObject("SELECT id FROM contents WHERE instance_id = ? AND slug = 'aviso'", UUID.class, instance);
            jdbcTemplate.update("UPDATE pages SET layout_data = ? WHERE id = ?", """
                {"template":"sections-v2","sections":[{"id":"s","columns":"50-50","slots":[[],[]],
                  "rows":[[],[{"columns":"100","slots":[[]]},{"columns":"38-62","slots":[[],[{"id":"%s","type":"content"}]]}]]}]}
                """.formatted(notice), publishedPage(instance, site, null, "Con filas", "con-filas", true));
            assertThat(completePage("/public/smoke-paginas/con-filas"))
                .contains("data-columns=\"100\"", "data-columns=\"38-62\"", "Texto del aviso");

            // RULE-CONTENT-006: lo que no está publicado solo lo ve quien puede editar ese sitio
            insert("contents (instance_id, site_id, title, slug, body, status, author_id) "
                + "VALUES (?, ?, 'Oferta', 'oferta', '<p>Oferta secreta</p>', 'DRAFT', ?)", instance, site, author);
            jdbcTemplate.update("UPDATE pages SET status = 'DRAFT', is_published = FALSE WHERE id = ?",
                publishedPage(instance, site, null, "Inicio nuevo", "inicio", true));
            jdbcTemplate.update("UPDATE pages SET status = 'ARCHIVED', is_published = FALSE WHERE id = ?",
                publishedPage(instance, site, null, "Pagina retirada", "retirada", true));
            for (String route : List.of("/public/", "/p/")) {
                for (String slug : List.of("oferta", "inicio", "retirada")) {
                    mockMvc.perform(get(route + "smoke-paginas/" + slug)).andExpect(status().isNotFound());
                }
                assertThat(completePage(route + "smoke-paginas"))
                    .as("la portada no usa una página sin publicar").doesNotContain("Inicio nuevo");
            }
            UUID otherSite = insert("sites (instance_id, organization_id, name, code) VALUES (?, ?, 'Otro', 'smoke-otro')", instance, org);
            UUID foreignInstance = newInstance("ajena");
            UUID siteRole = insert("roles (instance_id, name, description, level, scope) VALUES (?, 'REDACCION', 'Redacción', 30, 'SITE')", instance);
            jdbcTemplate.update("INSERT INTO role_permissions (role_id, permission_id) SELECT ?, id FROM permissions "
                + "WHERE name IN ('cms:pages:write', 'cms:content:write') AND instance_id IS NULL", siteRole);
            userWithRole(instance, "cliente", "VIEWER");
            userWithRole(foreignInstance, "editor-ajeno", "EDITOR");
            userWithRole(foreignInstance, "admin-ajeno", "ADMIN");
            siteMember(instance, "editora-otro-sitio", otherSite, siteRole);
            siteMember(instance, "editora", site, siteRole);
            Map<String, MockHttpSession> sessions = new java.util.HashMap<>();
            for (String username : List.of("cliente", "editor-ajeno", "admin-ajeno", "editora-otro-sitio", "editora", "autor-paginas")) {
                sessions.put(username, login(username));
            }
            for (String slug : List.of("oferta", "inicio", "retirada")) {
                String path = "/public/smoke-paginas/" + slug;
                for (String username : List.of("cliente", "editor-ajeno", "admin-ajeno", "editora-otro-sitio")) {
                    assertThat(mockMvc.perform(get(path).session(sessions.get(username))).andReturn().getResponse().getStatus())
                        .as(username + " en " + path).isEqualTo(404);
                }
                for (String username : List.of("editora", "autor-paginas")) {
                    assertThat(mockMvc.perform(get(path).session(sessions.get(username))).andReturn().getResponse().getStatus())
                        .as(username + " en " + path).isEqualTo(200);
                }
            }
            assertThat(mockMvc.perform(get("/public/smoke-paginas/oferta").session(sessions.get("editora")))
                .andReturn().getResponse().getContentAsString()).contains("Oferta secreta", "Modo Vista Previa");
            // El editor de páginas carga los borradores del sitio: solo para editores de su instancia
            String published = "/public/smoke-paginas/madre";
            assertThat(mockMvc.perform(get(published).session(sessions.get("autor-paginas")))
                .andReturn().getResponse().getContentAsString()).contains("Oferta");
            // El panel lateral muestra el sitio de la página y cambia a él al pulsar una entrada
            userWithRole(instance, "admin-paginas", "ADMIN");
            MockHttpSession admin = login("admin-paginas");
            admin.setAttribute("cms_active_site_id", otherSite);
            assertThat(widgetHtml(published, admin)).contains("id=\"panel-site-switch\"", "name=\"siteId\" value=\"" + site + "\"");
            mockMvc.perform(post("/admin/context/site").with(csrf()).session(admin)
                    .param("siteId", site.toString()).param("returnUrl", "/admin/cms/content"))
                .andExpect(result -> assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("/admin/cms/content"));
            assertThat(widgetHtml(published, admin)).doesNotContain("panel-site-switch");
            for (String username : List.of("editor-ajeno", "admin-ajeno")) {
                assertThat(mockMvc.perform(get(published).session(sessions.get(username)))
                    .andReturn().getResponse().getContentAsString()).as(username).doesNotContain("Oferta");
            }
        } finally {
            jdbcTemplate.update("DELETE FROM contents WHERE instance_id = ?", instance);
            jdbcTemplate.update("DELETE FROM pages WHERE instance_id = ?", instance);
            jdbcTemplate.update("DELETE FROM user_site_roles WHERE instance_id = ?", instance);
            jdbcTemplate.update("DELETE FROM user_roles WHERE user_id IN (SELECT id FROM users WHERE username IN ('editor-ajeno', 'admin-ajeno'))");
            jdbcTemplate.update("DELETE FROM users WHERE username IN ('editor-ajeno', 'admin-ajeno')");
            jdbcTemplate.update("DELETE FROM sites WHERE instance_id = ?", instance);
            jdbcTemplate.update("DELETE FROM user_roles WHERE user_id IN (SELECT id FROM users WHERE instance_id = ?)", instance);
            jdbcTemplate.update("DELETE FROM users WHERE instance_id = ?", instance);
            jdbcTemplate.update("DELETE FROM organizations WHERE instance_id = ?", instance);
        }
    }

    /** RULE-SEO-001 a 004: un robot sin sesión encuentra las páginas públicas y su dirección principal. */
    @Test
    void searchEnginesFindPublicPagesAndTheirMainAddress() throws Exception {
        UUID instance = newInstance("buscadores");
        try {
            UUID org = insert("organizations (instance_id, name, code) VALUES (?, 'Org', 'org-buscadores')", instance);
            UUID site = insert("sites (instance_id, organization_id, name, code, locale, supported_locales, config) VALUES "
                + "(?, ?, 'Tienda & Co', 'smoke-seo', 'es', 'es,en', '{\"isDefault\": true}'::jsonb)", instance, org);
            UUID author = userWithRole(instance, "autor-buscadores", "EDITOR");
            publishedPage(instance, site, null, "Inicio", "inicio", true);
            publishedPage(instance, site, null, "Interna", "interna", false);
            UUID about = publishedPage(instance, site, null, "Nosotros", "nosotros", true);
            jdbcTemplate.update("UPDATE pages SET seo_data = ? WHERE id = ?",
                "{\"title\":\"Quiénes \\\"somos\\\"\",\"image\":\"/cms/media/x.png\"}", about);
            insert("contents (instance_id, site_id, title, slug, body, status, author_id, seo_title) "
                + "VALUES (?, ?, 'Guia', 'guia', '<p>Texto</p>', 'PUBLISHED', ?, 'Guía para buscadores')", instance, site, author);

            assertThat(mockMvc.perform(get("/robots.txt")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .contains("Disallow: /admin", "Sitemap: http://localhost/sitemap.xml");
            var sitemap = mockMvc.perform(get("/sitemap.xml")).andExpect(status().isOk()).andReturn().getResponse();
            assertThat(sitemap.getContentType()).startsWith("application/xml");
            assertThat(sitemap.getContentAsString())
                .contains("<loc>http://localhost/</loc>", "/public/smoke-seo/nosotros</loc>", "/public/smoke-seo/guia</loc>")
                .doesNotContain("interna", "/public/smoke-seo/inicio");

            for (String route : List.of("/", "/public/smoke-seo", "/public/smoke-seo/inicio", "/p/smoke-seo")) {
                assertThat(completePage(route)).as(route)
                    .containsOnlyOnce("<link rel=\"canonical\" href=\"http://localhost/\"/>")
                    .contains("property=\"og:site_name\" content=\"Tienda &amp; Co\"");
            }
            String url = "http://localhost/public/smoke-seo/nosotros";
            assertThat(completePage("/public/smoke-seo/nosotros?lang=en"))
                .contains("rel=\"canonical\" href=\"" + url + "?lang=en\"", "hreflang=\"es\" href=\"" + url + "\"",
                    "hreflang=\"x-default\" href=\"" + url + "\"", "content=\"Quiénes &quot;somos&quot;\"",
                    "property=\"og:image\" content=\"http://localhost/cms/media/x.png\"");
            assertThat(completePage("/public/smoke-seo/guia"))
                .contains("<title>Guía para buscadores</title>", "property=\"og:type\" content=\"article\"");
            assertThat(mockMvc.perform(get("/private/smoke-seo/interna").session(login("autor-buscadores")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .doesNotContain("rel=\"canonical\"", "og:url");
        } finally {
            jdbcTemplate.update("DELETE FROM contents WHERE instance_id = ?", instance);
            jdbcTemplate.update("DELETE FROM pages WHERE instance_id = ?", instance);
            jdbcTemplate.update("DELETE FROM sites WHERE instance_id = ?", instance);
            jdbcTemplate.update("DELETE FROM user_roles WHERE user_id IN (SELECT id FROM users WHERE instance_id = ?)", instance);
            jdbcTemplate.update("DELETE FROM users WHERE instance_id = ?", instance);
            jdbcTemplate.update("DELETE FROM organizations WHERE instance_id = ?", instance);
        }
    }

    private void siteMember(UUID instance, String username, UUID site, UUID role) {
        UUID user = userWithRole(instance, username, "VIEWER");
        jdbcTemplate.update("INSERT INTO user_site_roles (instance_id, user_id, site_id, role_id) VALUES (?, ?, ?, ?)",
            instance, user, site, role);
    }

    private UUID publishedPage(UUID instance, UUID site, UUID parent, String title, String slug, boolean isPublic) {
        return insert("pages (instance_id, site_id, page_type_id, parent_page_id, title, slug, is_public, is_published, status) "
            + "SELECT ?, ?, id, ?, ?, ?, ?, TRUE, 'PUBLISHED' FROM page_types WHERE instance_id IS NULL AND code = 'CONTENT'",
            instance, site, parent, title, slug, isPublic);
    }

    private String completePage(String path) throws Exception {
        String html = mockMvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(html.strip()).as(path).endsWith("</html>");
        return html;
    }

    @Test
    void contextStartsAndHealthIsUp() throws Exception {
        mockMvc.perform(get("/actuator/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void springObjectMapperIsJackson3AndToleratesNullPrimitives() {
        // Fase 1b: el único ObjectMapper del contexto es el de Jackson 3 (tools.jackson), configurado
        // con la tolerancia de Jackson 2 a null en primitivos (application.yml).
        assertThat(objectMapper.isEnabled(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)).isFalse();
        record Sample(int count, boolean flag) {}
        Sample sample = objectMapper.readValue("{\"count\":null,\"flag\":null}", Sample.class);
        assertThat(sample.count()).isZero();
        assertThat(sample.flag()).isFalse();
    }

    @Test
    void flywayAppliedAllPlatformMigrations() {
        Integer failed = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM blocktics_schema_history WHERE success = false", Integer.class);
        Integer latest = jdbcTemplate.queryForObject(
            "SELECT max(CAST(version AS integer)) FROM blocktics_schema_history WHERE success = true", Integer.class);
        assertThat(failed).isZero();
        // La última migración aplicada no puede ser anterior a V54 (retiro de las plantillas de página).
        assertThat(latest).isGreaterThanOrEqualTo(54);
    }

    @Test
    void apiCorsRejectsEveryOtherOriginByDefault() throws Exception {
        for (String origin : List.of("http://localhost:3000", "http://127.0.0.1:8080", "https://portal.blocktics.io")) {
            mockMvc.perform(options("/api/v1/auth/login")
                    .header("Origin", origin).header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
        }
    }

    @Test
    void onlySuperAdminCanReloadPlugins() throws Exception {
        mockMvc.perform(post("/admin/lifecycle/scan").with(csrf()).with(user("admin-prueba").roles("ADMIN")))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/lifecycle/scan").with(csrf()).with(user("super-prueba").roles("SUPER_ADMIN")))
            .andExpect(redirectedUrl("/admin/lifecycle"));
    }

    @Test
    void loginPageRendersWithCsrfToken() throws Exception {
        MvcResult result = mockMvc.perform(get("/login"))
            .andExpect(status().isOk())
            .andReturn();
        String html = result.getResponse().getContentAsString();
        assertThat(html).contains("name=\"username\"").contains("name=\"password\"").contains("name=\"_csrf\"");
    }

    @Test
    void formLoginWithoutCsrfIsRejected() throws Exception {
        mockMvc.perform(post("/login")
                .param("username", ADMIN_USERNAME)
                .param("password", ADMIN_PASSWORD))
            .andExpect(status().isForbidden());
    }

    @Test
    void formLoginWithWrongPasswordGoesBackToLogin() throws Exception {
        mockMvc.perform(post("/login").with(csrf())
                .param("username", "nobody-" + UUID.randomUUID())
                .param("password", "Wrong-Password#2026"))
            .andExpect(status().is3xxRedirection())
            .andExpect(result -> assertThat(result.getResponse().getRedirectedUrl()).contains("/login?error"));
    }

    @Test
    void formLoginOpensAdminSessionAndRendersPanel() throws Exception {
        MvcResult login = mockMvc.perform(post("/login").with(csrf())
                .param("username", ADMIN_USERNAME)
                .param("password", ADMIN_PASSWORD))
            .andExpect(status().is3xxRedirection())
            .andReturn();
        String target = login.getResponse().getRedirectedUrl();
        assertThat(target).doesNotContain("error").doesNotContain("locked");

        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        assertThat(session).isNotNull();

        // El panel exige sesión: sin ella redirige al login.
        mockMvc.perform(get("/admin"))
            .andExpect(status().is3xxRedirection())
            .andExpect(result -> assertThat(result.getResponse().getRedirectedUrl()).contains("/login"));

        // Con sesión: el dashboard renderiza con el layout admin, y los enlaces protegidos con
        // sec:authorize (dialecto thymeleaf-extras-springsecurity) aparecen para un SUPER_ADMIN.
        MvcResult dashboard = mockMvc.perform(get("/admin/dashboard").session(session)).andReturn();
        assertThat(dashboard.getResponse().getStatus())
            .as("GET /admin/dashboard con sesión (redirige a: %s)", dashboard.getResponse().getRedirectedUrl())
            .isEqualTo(200);
        String html = dashboard.getResponse().getContentAsString();
        assertThat(html).contains("href=\"/admin/instances\"").contains("href=\"/admin/permissions\"");
        assertThat(html).doesNotContain("sec:authorize");

        for (String path : List.of("/admin/cms/pages", "/admin/cms/sites?tab=templates", "/admin/cms/templates/new")) {
            String screen = mockMvc.perform(get(path).session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
            assertThat(screen.strip()).as(path).endsWith("</html>");
        }
    }

    @Test
    void fourthAdminLoginExpiresTheOldestSession() throws Exception {
        // RULE-SESSION-001 con Spring Security 7: maximumSessions(3) expira la sesión más vieja.
        List<MockHttpSession> sessions = new java.util.ArrayList<>();
        for (int i = 0; i < 4; i++) {
            sessions.add(loginAdmin());
        }
        assertAdminPanelOpens(sessions.get(3));
        // La sesión expirada vuelve al login con aviso (no el 200 con texto plano por defecto de Spring Security).
        mockMvc.perform(get("/admin/dashboard").session(sessions.get(0)))
            .andExpect(status().is3xxRedirection())
            .andExpect(result -> assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("/login?expired"));
        mockMvc.perform(get("/login").param("expired", ""))
            .andExpect(status().isOk())
            .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                .contains("Tu sesión se cerró porque entraste desde otro dispositivo"));

        // En una ruta pública no se pide entrar: se repite la visita como anónimo, sin bucle.
        sessions.add(loginAdmin());
        MockHttpSession expired = sessions.get(1);
        mockMvc.perform(get("/public/no-existe?lang=es").session(expired))
            .andExpect(result -> assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("/public/no-existe?lang=es"));
        assertThat(expired.isInvalid()).isTrue();
        mockMvc.perform(get("/public/no-existe?lang=es"))
            .andExpect(result -> assertThat(result.getResponse().getRedirectedUrl()).isNull());
    }

    @Test
    void logoutRequiresPostWithCsrfAndClosesTheSession() throws Exception {
        MockHttpSession session = loginAdmin();

        // GET /admin/logout no cierra sesión (solo POST, para que un enlace o <img> no la cierre).
        mockMvc.perform(get("/admin/logout").session(session));
        assertAdminPanelOpens(session);
        // POST sin token CSRF: rechazado y la sesión sigue viva.
        mockMvc.perform(post("/admin/logout").session(session)).andExpect(status().isForbidden());
        assertAdminPanelOpens(session);

        mockMvc.perform(post("/admin/logout").session(session).with(csrf()))
            .andExpect(status().is3xxRedirection())
            .andExpect(result -> assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("/login?logout"));
        assertThat(session.isInvalid()).isTrue();
    }

    private MockHttpSession loginAdmin() throws Exception {
        return login(ADMIN_USERNAME);
    }

    private MockHttpSession login(String username) throws Exception {
        MvcResult login = mockMvc.perform(post("/login").with(csrf())
                .param("username", username)
                .param("password", ADMIN_PASSWORD))
            .andExpect(status().is3xxRedirection())
            .andReturn();
        assertThat(login.getResponse().getRedirectedUrl()).doesNotContain("error").doesNotContain("locked");
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        assertThat(session).isNotNull();
        return session;
    }

    /** Los widgets del inicio leen SQL real y solo la instancia activa. */
    @Test
    void dashboardWidgetsShowOnlyTheActiveInstance() throws Exception {
        MockHttpSession session = loginAdmin();
        UUID mine = newInstance("inicio-propia");
        UUID other = newInstance("inicio-ajena");
        for (Map.Entry<UUID, String> e : Map.of(mine, "Pagina propia", other, "Pagina ajena").entrySet()) {
            UUID i = e.getKey();
            UUID org = insert("organizations (instance_id, name, code) VALUES (?, 'Org', 'org')", i);
            UUID site = insert("sites (instance_id, organization_id, name, code, domain) VALUES (?, ?, 'Sitio', 'sitio', ?)",
                i, org, i + ".test");
            UUID type = jdbcTemplate.queryForObject("SELECT id FROM page_types WHERE instance_id IS NULL AND code = 'CONTENT'", UUID.class);
            insert("pages (instance_id, site_id, page_type_id, title, slug) VALUES (?, ?, ?, ?, 'inicio')", i, site, type, e.getValue());
            jdbcTemplate.update("INSERT INTO site_visits_daily (instance_id, site_id, day, page, source, device, views, visitors) "
                + "VALUES (?, ?, (now() AT TIME ZONE 'America/Bogota')::date, 'inicio', 'directo', 'movil', 7, 3)", i, site);
        }
        session.setAttribute("admin_active_instance_id", mine);
        for (String scope : List.of("sitio", "global")) {
            if ("global".equals(scope)) {
                session.setAttribute("cms_active_site_id", io.blocktics.platform.api.SiteSummary.GLOBAL_SCOPE_ID);
            }
            for (String widget : List.of("visits", "recent")) {
                assertThat(widgetHtml("/admin/cms/widgets/" + widget, session)).as("%s en %s", widget, scope)
                    .contains("Pagina propia").doesNotContain("Pagina ajena");
            }
        }
        assertThat(widgetHtml("/admin/dashboard/health", session)).contains("Estado del sistema");
        assertThat(widgetHtml("/admin/cms/widgets/stats", session)).contains("borrador");
    }

    /** RULE-MONITOR-001: tarjeta y pantalla con datos reales, solo para SUPER_ADMIN. */
    @Test
    void monitoringIsOnlyForSuperAdmin() throws Exception {
        MockHttpSession session = loginAdmin();
        assertThat(widgetHtml("/admin/dashboard", session)).contains("hx-get=\"/admin/monitoring/card\"")
            .doesNotContain("hx-get=\"/admin/dashboard/health\"");
        assertThat(widgetHtml("/admin/monitoring/card", session)).contains("Encendido", "Hilos bloqueados", "stroke-dasharray");
        assertThat(widgetHtml("/admin/monitoring", session))
            .contains("Base de datos · funciona", "Núcleo de BlockTics", "Conexiones a la base", "monitoring.js");
        assertThat(widgetHtml("/admin/monitoring/detail", session)).contains("Por aplicación").doesNotContain("admin-sidebar", "monitoring.js");
        for (String path : List.of("", "/card", "/detail")) {
            mockMvc.perform(get("/admin/monitoring" + path).with(user("admin-prueba").roles("ADMIN")))
                .andExpect(status().isForbidden());
        }
    }

    private String widgetHtml(String url, MockHttpSession session) throws Exception {
        return mockMvc.perform(get(url).session(session)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
    }

    private void assertAdminPanelOpens(MockHttpSession session) throws Exception {
        mockMvc.perform(get("/admin/dashboard").session(session)).andExpect(status().isOk());
    }

    @Test
    void userPreferencesRoundTripThroughJsonb() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("density", "compact");
        nested.put("columns", 3);
        Map<String, Object> preferences = new LinkedHashMap<>();
        preferences.put("theme", "dark");
        preferences.put("notifications", true);
        preferences.put("favorites", List.of("cms", "workflows"));
        preferences.put("layout", nested);
        preferences.put("label", "Diseño ñandú");

        UUID userId = transactionTemplate.execute(tx -> {
            User user = userRepository.findByUsername(ADMIN_USERNAME).orElseThrow();
            user.setPreferences(preferences);
            return userRepository.save(user).getId();
        });

        Map<String, Object> reloaded = transactionTemplate.execute(tx ->
            userRepository.findById(userId).orElseThrow().getPreferences());
        assertThat(reloaded).isEqualTo(preferences);

        String density = jdbcTemplate.queryForObject(
            "SELECT preferences->'layout'->>'density' FROM users WHERE id = ?", String.class, userId);
        assertThat(density).isEqualTo("compact");
    }

    @Test
    void tokenBlacklistUsesRedisWithJsonHashValues() {
        String jti = "smoke-" + UUID.randomUUID();
        tokenBlacklistService.blacklistJti(jti, 60_000);
        assertThat(tokenBlacklistService.isJtiBlacklisted(jti)).isTrue();
        assertThat(tokenBlacklistService.isJtiBlacklisted("smoke-otro")).isFalse();

        String opaqueToken = "smoke-token-" + UUID.randomUUID();
        tokenBlacklistService.blacklistToken(opaqueToken, 60_000);
        assertThat(tokenBlacklistService.isTokenBlacklisted(opaqueToken)).isTrue();

        // Formato en Redis de los valores de hash: mismo JSON que escribía GenericJackson2JsonRedisSerializer,
        // así las claves guardadas antes de Boot 4 se siguen leyendo con el serializador de Jackson 3.
        String infoKey = stringRedisTemplate.keys("jwt:info:*").stream().findFirst().orElseThrow();
        Object reason = stringRedisTemplate.opsForHash().get(infoKey, "reason");
        assertThat(reason).isEqualTo("\"LOGOUT\"");
    }

    @Test
    void pf4jRejectsModulesBuiltAgainstSpringBoot3() throws Exception {
        // Fase 4: un JAR del workspace-template de Spring Boot 3.5 (o sin la marca) no llega a cargarse.
        Path jarDir = Files.createTempDirectory("bt-smoke-jar");
        try {
            for (String bootVersion : new String[]{"3.5.16", null}) {
                Path jar = createPluginJar(jarDir, SmokeHotRestPlugin.ID, "rest",
                    SmokeHotRestPlugin.Config.class, List.of(), bootVersion);
                assertThatThrownBy(() -> pluginRuntime.loadModule(jar, true))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Spring Boot")
                    .hasMessageContaining(SmokeHotRestPlugin.ID + ".jar");
                assertThat(pluginRuntime.isModuleLoaded(SmokeHotRestPlugin.ID)).isFalse();
            }
            assertRejectedWithoutAuth("/api/v1/smoke-hot/public/ping");
        } finally {
            FileSystemUtils.deleteRecursively(jarDir);
        }
    }

    @Test
    void pf4jModuleHotDeploysAndUndeploysPublicEndpoint() throws Exception {
        String publicPing = "/api/v1/smoke-hot/public/ping";
        String privatePing = "/api/v1/smoke-hot/private/ping";

        // Antes de cargar: la ruta no es pública (la cadena /api/** exige autenticación).
        assertRejectedWithoutAuth(publicPing);

        Path jarDir = Files.createTempDirectory("bt-smoke-jar");
        try {
            Path jar = createPluginJar(jarDir, SmokeHotRestPlugin.ID, "rest",
                SmokeHotRestPlugin.Config.class, List.of());
            PluginRuntime.LoadedPluginModule module = pluginRuntime.loadModule(jar, true);
            try {
                assertThat(module.id()).isEqualTo(SmokeHotRestPlugin.ID);
                assertThat(pluginRuntime.isModuleLoaded(SmokeHotRestPlugin.ID)).isTrue();

                // Cargado: el controlador del sub-contexto hijo responde y su ruta pública no pide sesión.
                MvcResult pong = mockMvc.perform(get(publicPing)).andExpect(status().isOk()).andReturn();
                assertThat(pong.getResponse().getContentAsString()).isEqualTo("pong");

                // RULE-MONITOR-001: el fallo de un plugin se le atribuye a él, sin su mensaje ni la dirección real.
                assertThatThrownBy(() -> mockMvc.perform(get("/api/v1/smoke-hot/public/fail/ana@example.test")))
                    .hasRootCauseInstanceOf(IllegalStateException.class);
                assertThat(widgetHtml("/admin/monitoring", loginAdmin()))
                    .contains("Smoke Hot REST", "IllegalStateException", "GET /api/v1/smoke-hot/public/fail/{email}")
                    .doesNotContain("ana@example.test", "sin saldo");

                // Lo que el módulo no declaró como público sigue protegido.
                assertRejectedWithoutAuth(privatePing);
            } finally {
                pluginRuntime.unloadModule(SmokeHotRestPlugin.ID);
            }

            // Descargado: la ruta pública se revoca y el endpoint deja de responder sin autenticación.
            assertThat(pluginRuntime.isModuleLoaded(SmokeHotRestPlugin.ID)).isFalse();
            assertRejectedWithoutAuth(publicPing);
        } finally {
            FileSystemUtils.deleteRecursively(jarDir);
        }
    }

    /** RULE-PLUGIN-001 a 003 desde el panel: subir, revisar, activar, retirar. */
    @Test
    void uploadedModuleRunsOnlyAfterConfirmation() throws Exception {
        String ping = "/api/v1/smoke-hot/public/ping";
        Path jarDir = Files.createTempDirectory("bt-smoke-jar");
        try {
            byte[] jar = Files.readAllBytes(createPluginJar(jarDir, SmokeHotRestPlugin.ID, "rest",
                SmokeHotRestPlugin.Config.class, List.of()));
            MockMultipartFile file = new MockMultipartFile("file", "smoke.jar", "application/java-archive", jar);
            mockMvc.perform(multipart("/admin/lifecycle/upload").file(file).with(csrf())
                    .with(user("admin-prueba").roles("ADMIN")))
                .andExpect(status().isForbidden());

            MockHttpSession session = loginAdmin();
            String review = mockMvc.perform(multipart("/admin/lifecycle/upload").file(file).with(csrf()).session(session))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
            assertThat(review).startsWith("/admin/lifecycle/review/");
            assertThat(widgetHtml(review, session)).contains("Módulo nuevo", "SHA-256", "Activar");
            assertThat(pluginRuntime.isModuleLoaded(SmokeHotRestPlugin.ID)).isFalse();
            assertRejectedWithoutAuth(ping);

            mockMvc.perform(post(review + "/activate").with(csrf()).session(session))
                .andExpect(redirectedUrl("/admin/lifecycle"))
                .andExpect(flash().attributeExists("successMessage"))
                .andExpect(flash().attributeCount(1));
            mockMvc.perform(get(ping)).andExpect(status().isOk());
            assertThat(widgetHtml("/admin/lifecycle", session)).contains("Módulos del servidor", "smoke.jar");

            mockMvc.perform(post("/admin/lifecycle/modules/disable").param("moduleId", SmokeHotRestPlugin.ID)
                .with(csrf()).session(session)).andExpect(redirectedUrl("/admin/lifecycle"));
            assertRejectedWithoutAuth(ping);
            assertThat(widgetHtml("/admin/lifecycle", session)).contains("Retirados", "smoke.jar");
        } finally {
            pluginRuntime.unloadModule(SmokeHotRestPlugin.ID);
            FileSystemUtils.deleteRecursively(jarDir);
        }
    }

    /**
     * Cadena de ADR-0061: un módulo {@code service} exporta su bean al contexto compartido de plugins y un
     * módulo {@code widget-web} hermano lo inyecta y registra un componente en el catálogo del Page Builder.
     */
    @Test
    void pf4jServiceModuleFeedsWidgetWebModule() throws Exception {
        String serviceId = SmokeGreetingServicePlugin.ID;
        String widgetId = SmokeGreetingWidgetPlugin.ID;
        String widgetCode = SmokeGreetingWidgetPlugin.WIDGET_CODE;

        Path jarDir = Files.createTempDirectory("bt-smoke-jar");
        try {
            Path serviceJar = createPluginJar(jarDir, serviceId, "service",
                SmokeGreetingServicePlugin.Config.class, List.of());
            Path widgetJar = createPluginJar(jarDir, widgetId, "widget-web",
                SmokeGreetingWidgetPlugin.Config.class, List.of(serviceId));

            // Sin el -service cargado, el -widget-web se rechaza por su "requires".
            assertThatThrownBy(() -> pluginRuntime.loadModule(widgetJar, true))
                .hasMessageContaining(serviceId);
            assertThat(pageWidgetCatalog.findByCode(widgetCode)).isEmpty();

            pluginRuntime.loadModule(serviceJar, true);
            try {
                pluginRuntime.loadModule(widgetJar, true);
                try {
                    // El widget aparece en el Page Builder y su descripción salió del servicio inyectado.
                    assertThat(pageWidgetCatalog.findByCode(widgetCode))
                        .get()
                        .extracting(PageWidgetDefinition::description)
                        .isEqualTo("Hola, Page Builder");
                } finally {
                    pluginRuntime.unloadModule(widgetId);
                }
                // Al descargar el -widget-web, el componente sale del catálogo.
                assertThat(pageWidgetCatalog.findByCode(widgetCode)).isEmpty();
            } finally {
                pluginRuntime.unloadModule(serviceId);
            }
            assertThat(pluginRuntime.isModuleLoaded(serviceId)).isFalse();
        } finally {
            FileSystemUtils.deleteRecursively(jarDir);
        }
    }

    /** La cadena /api/** responde hoy 403 a peticiones anónimas (no define entry point 401); ambas son rechazo. */
    private void assertRejectedWithoutAuth(String path) throws Exception {
        int code = mockMvc.perform(get(path)).andReturn().getResponse().getStatus();
        assertThat(code).as("GET %s sin autenticación", path).isIn(401, 403);
    }

    /**
     * JAR mínimo de un módulo PF4J: solo MANIFEST.MF y plugin.json. Las clases vienen del classpath de test
     * (el classloader de PF4J delega en el padre).
     */
    private static Path createPluginJar(Path dir, String id, String moduleType, Class<?> configClass,
                                        List<String> requires) throws IOException {
        return createPluginJar(dir, id, moduleType, configClass, requires, "4.2.1");
    }

    /** @param springBootVersion valor de {@code Spring-Boot-Version} en MANIFEST.MF; {@code null} lo omite. */
    private static Path createPluginJar(Path dir, String id, String moduleType, Class<?> configClass,
                                        List<String> requires, String springBootVersion) throws IOException {
        Path target = dir.resolve(id + ".jar");
        String requiresJson = requires.stream().map(r -> "\"" + r + "\"").collect(Collectors.joining(", "));
        String pluginJson = """
            {
              "id": "%s",
              "name": "%s",
              "version": "1.0.0",
              "coreVersionRange": ">=1.0.0",
              "category": "test",
              "moduleType": "%s",
              "configClass": "%s",
              "requires": [%s]
            }
            """.formatted(id, id, moduleType, configClass.getName(), requiresJson);
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().putValue("Plugin-Id", id);
        manifest.getMainAttributes().putValue("Plugin-Version", "1.0.0");
        if (springBootVersion != null) {
            manifest.getMainAttributes().putValue("Spring-Boot-Version", springBootVersion);
        }
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(target), manifest)) {
            jos.putNextEntry(new JarEntry("META-INF/blocktics/plugin.json"));
            jos.write(pluginJson.getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
        }
        return target;
    }

    private static String tempDir(String prefix) {
        try {
            return Files.createTempDirectory(prefix).toAbsolutePath().toString();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
