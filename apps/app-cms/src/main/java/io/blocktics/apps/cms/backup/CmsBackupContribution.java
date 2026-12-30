package io.blocktics.apps.cms.backup;

import io.blocktics.apps.cms.service.CmsMediaService;
import io.blocktics.platform.backup.BackupCategory;
import io.blocktics.platform.backup.BackupContext;
import io.blocktics.platform.backup.BackupContribution;
import io.blocktics.platform.backup.BackupDescriptor;
import io.blocktics.platform.backup.BackupMediaRef;
import io.blocktics.platform.backup.BackupReader;
import io.blocktics.platform.backup.BackupScope;
import io.blocktics.platform.backup.BackupWriter;
import io.blocktics.platform.backup.RestoreContext;
import io.blocktics.platform.backup.RestoreReport;
import io.blocktics.platform.backup.RestoreTables;
import io.blocktics.platform.storage.MediaStorage;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Contribuidor de respaldo de {@code app-cms} (ADR-0060):
 * sitios, apariencia/temas, menús, estructuras, plantillas, componentes, tableros,
 * páginas, contenidos, traducciones, formularios y biblioteca de medios.
 */
@Component
public class CmsBackupContribution implements BackupContribution {

    private static final BackupDescriptor DESCRIPTOR = new BackupDescriptor(
            "app-cms",
            "CMS (Sitios, Apariencia, Páginas, Contenidos y Medios)",
            "1.0.0",
            60,
            Set.of(BackupScope.INSTANCE, BackupScope.SITE),
            Set.of(BackupCategory.CONFIG, BackupCategory.DATA, BackupCategory.MEDIA)
    );

    private final JdbcTemplate jdbc;
    private final MediaStorage storage;

    public CmsBackupContribution(JdbcTemplate jdbc, MediaStorage storage) {
        this.jdbc = jdbc;
        this.storage = storage;
    }

    @Override
    public BackupDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void exportConfig(BackupContext ctx, BackupWriter writer) throws IOException {
        UUID instanceId = ctx.instanceId();
        UUID siteId = ctx.siteId();

        // De lo que dependen sitios y páginas; los tipos de página comunes solo sirven para reconocerlos por código
        writer.writeJson("organizations.json", normalizeRows(
                jdbc.queryForList("SELECT * FROM organizations WHERE instance_id = ? ORDER BY code", instanceId)));
        writer.writeJson("page-types.json", normalizeRows(
                jdbc.queryForList("SELECT * FROM page_types WHERE instance_id = ? OR instance_id IS NULL ORDER BY code", instanceId)));
        writer.writeJson("themes.json", normalizeRows(ctx.isSiteScoped()
                ? jdbc.queryForList("SELECT * FROM themes WHERE instance_id = ? AND (site_id IS NULL OR site_id = ?) ORDER BY code", instanceId, siteId)
                : jdbc.queryForList("SELECT * FROM themes WHERE instance_id = ? ORDER BY code", instanceId)));

        // Sitios y temas (incluye sites.config.theme)
        List<Map<String, Object>> sites = ctx.isSiteScoped()
                ? jdbc.queryForList("SELECT * FROM sites WHERE instance_id = ? AND id = ? ORDER BY name", instanceId, siteId)
                : jdbc.queryForList("SELECT * FROM sites WHERE instance_id = ? ORDER BY name", instanceId);
        writer.writeJson("sites.json", normalizeRows(sites));

        // Menús de navegación
        List<Map<String, Object>> menus = ctx.isSiteScoped()
                ? jdbc.queryForList("SELECT * FROM cms_navigation_menus WHERE instance_id = ? AND (site_id IS NULL OR site_id = ?) ORDER BY name", instanceId, siteId)
                : jdbc.queryForList("SELECT * FROM cms_navigation_menus WHERE instance_id = ? ORDER BY name", instanceId);
        writer.writeJson("navigation-menus.json", normalizeRows(menus));

        // Estructuras y plantillas
        writer.writeJson("content-structures.json", normalizeRows(
                jdbc.queryForList("SELECT * FROM content_structures WHERE instance_id = ? ORDER BY name", instanceId)));
        writer.writeJson("content-templates.json", normalizeRows(
                jdbc.queryForList("SELECT * FROM content_templates WHERE instance_id = ? ORDER BY name", instanceId)));
        writer.writeJson("display-templates.json", normalizeRows(
                jdbc.queryForList("SELECT * FROM cms_display_templates WHERE instance_id = ? ORDER BY name", instanceId)));
        writer.writeJson("page-templates.json", normalizeRows(
                jdbc.queryForList("SELECT * FROM templates WHERE instance_id = ? ORDER BY name", instanceId)));
        writer.writeJson("components.json", normalizeRows(
                jdbc.queryForList("SELECT * FROM components WHERE instance_id = ? ORDER BY name", instanceId)));

        // Tableros (V41): son de la instancia, no de un sitio
        writer.writeJson("dashboards.json", normalizeRows(
                jdbc.queryForList("SELECT * FROM dashboards WHERE instance_id = ? ORDER BY code", instanceId)));
    }

    @Override
    public void exportData(BackupContext ctx, BackupWriter writer) throws IOException {
        UUID instanceId = ctx.instanceId();
        UUID siteId = ctx.siteId();

        // Páginas
        List<Map<String, Object>> pages = ctx.isSiteScoped()
                ? jdbc.queryForList("SELECT * FROM pages WHERE instance_id = ? AND site_id = ? ORDER BY slug", instanceId, siteId)
                : jdbc.queryForList("SELECT * FROM pages WHERE instance_id = ? ORDER BY site_id, slug", instanceId);
        writeNdjson(writer, "pages.ndjson", pages);

        // Traducciones de páginas (V48)
        List<Map<String, Object>> pageTranslations = ctx.isSiteScoped()
                ? jdbc.queryForList(
                "SELECT pt.* FROM page_translations pt JOIN pages p ON p.id = pt.page_id " +
                        "WHERE p.instance_id = ? AND p.site_id = ? ORDER BY pt.page_id, pt.locale", instanceId, siteId)
                : jdbc.queryForList(
                "SELECT pt.* FROM page_translations pt JOIN pages p ON p.id = pt.page_id " +
                        "WHERE p.instance_id = ? ORDER BY pt.page_id, pt.locale", instanceId);
        writeNdjson(writer, "page-translations.ndjson", pageTranslations);

        // Contenidos
        List<Map<String, Object>> contents = ctx.isSiteScoped()
                ? jdbc.queryForList("SELECT * FROM contents WHERE instance_id = ? AND (site_id IS NULL OR site_id = ?) ORDER BY created_at", instanceId, siteId)
                : jdbc.queryForList("SELECT * FROM contents WHERE instance_id = ? ORDER BY created_at", instanceId);
        writeNdjson(writer, "contents.ndjson", contents);

        // Traducciones de contenidos (V48/V50)
        List<Map<String, Object>> contentTranslations = ctx.isSiteScoped()
                ? jdbc.queryForList(
                "SELECT ct.* FROM content_translations ct JOIN contents c ON c.id = ct.content_id " +
                        "WHERE c.instance_id = ? AND (c.site_id IS NULL OR c.site_id = ?) ORDER BY ct.content_id, ct.locale",
                instanceId, siteId)
                : jdbc.queryForList(
                "SELECT ct.* FROM content_translations ct JOIN contents c ON c.id = ct.content_id " +
                        "WHERE c.instance_id = ? ORDER BY ct.content_id, ct.locale",
                instanceId);
        writeNdjson(writer, "content-translations.ndjson", contentTranslations);

        // Metadatos de biblioteca de medios (siempre incluidos aunque includeMedia=false)
        List<Map<String, Object>> mediaRows = ctx.isSiteScoped()
                ? jdbc.queryForList("SELECT * FROM cms_media WHERE instance_id = ? AND (site_id IS NULL OR site_id = ?) ORDER BY created_at", instanceId, siteId)
                : jdbc.queryForList("SELECT * FROM cms_media WHERE instance_id = ? ORDER BY created_at", instanceId);
        writeNdjson(writer, "media-metadata.ndjson", mediaRows);
    }

    @Override
    public List<BackupMediaRef> exportMediaRefs(BackupContext ctx) {
        UUID instanceId = ctx.instanceId();
        UUID siteId = ctx.siteId();

        List<Map<String, Object>> rows = ctx.isSiteScoped()
                ? jdbc.queryForList(
                "SELECT storage_path, file_name, mime_type, size_bytes FROM cms_media " +
                        "WHERE instance_id = ? AND (site_id IS NULL OR site_id = ?) ORDER BY created_at",
                instanceId, siteId)
                : jdbc.queryForList(
                "SELECT storage_path, file_name, mime_type, size_bytes FROM cms_media " +
                        "WHERE instance_id = ? ORDER BY created_at",
                instanceId);

        return rows.stream()
                .filter(r -> r.get("storage_path") != null)
                .map(r -> new BackupMediaRef(
                        r.get("storage_path").toString(),
                        r.get("file_name") != null ? r.get("file_name").toString() : "",
                        r.get("mime_type") != null ? r.get("mime_type").toString() : "application/octet-stream",
                        r.get("size_bytes") instanceof Number n ? n.longValue() : 0L
                ))
                .toList();
    }

    @Override
    public RestoreReport restoreConfig(RestoreContext ctx, BackupReader reader) throws IOException {
        RestoreTables tables = new RestoreTables(jdbc, ctx);

        RestoreTables.Import organizations = tables.into("organizations").naturalKey("code")
                .laterReference("parent_organization_id", "organizations", "organizations");
        reader.readRows("organizations.json").forEach(organizations::row);
        organizations.finish();

        RestoreTables.Import sites = tables.into("sites").naturalKey("organization_id", "code")
                .reference("organization_id", "organizations")
                .laterReference("theme_id", "themes", "themes");
        for (Map<String, Object> site : reader.readRows("sites.json")) {
            useExistingOrganization(ctx, tables, site);
            clearTakenDomain(ctx, tables, site);
            sites.row(site);
        }
        RestoreTables.Import themes = tables.into("themes").naturalKey("organization_id", "site_id", "code")
                .reference("organization_id", "organizations").reference("site_id", "sites");
        reader.readRows("themes.json").forEach(themes::row);
        sites.finish();

        restoreRows(reader, "content-structures.json",
                tables.into("content_structures").naturalKey("site_id", "code").reference("site_id", "sites"));
        restoreRows(reader, "content-templates.json",
                tables.into("content_templates").naturalKey("code").reference("site_id", "sites")
                        .reference("structure_id", "content_structures"));
        // Los respaldos antiguos traen también las plantillas de página, que ya no existen
        RestoreTables.Import siteTemplates = tables.into("templates").naturalKey("site_id", "code").reference("site_id", "sites");
        for (Map<String, Object> template : reader.readRows("page-templates.json")) {
            if ("SITE".equals(template.get("type"))) siteTemplates.row(template);
        }
        restoreRows(reader, "navigation-menus.json",
                tables.into("cms_navigation_menus").naturalKey("code").reference("site_id", "sites"));
        restoreRows(reader, "display-templates.json",
                tables.into("cms_display_templates").naturalKey("code").reference("site_id", "sites"));
        restoreRows(reader, "components.json",
                tables.into("components").naturalKey("organization_id", "site_id", "code")
                        .reference("organization_id", "organizations").reference("site_id", "sites"));
        restoreRows(reader, "dashboards.json", tables.into("dashboards").naturalKey("code"));

        RestoreTables.Import pageTypes = tables.into("page_types").naturalKey("code")
                .optionalReference("default_structure_id", "content_structures")
                .optionalReference("default_template_id", "templates");
        for (Map<String, Object> type : reader.readRows("page-types.json")) {
            if (type.get("instance_id") != null) {
                pageTypes.row(type);
                continue;
            }
            jdbc.queryForList("SELECT id FROM page_types WHERE instance_id IS NULL AND code = ?", UUID.class,
                            RestoreTables.text(type.get("code")))
                    .forEach(id -> ctx.ids().put("page_types", RestoreTables.uuid(type.get("id")), id));
        }
        return tables.report(DESCRIPTOR.moduleId());
    }

    @Override
    public RestoreReport restoreData(RestoreContext ctx, BackupReader reader) throws IOException {
        RestoreTables tables = new RestoreTables(jdbc, ctx);

        restoreMedia(ctx, reader, tables);

        RestoreTables.Import pages = tables.into("pages").naturalKey("site_id", "slug")
                .reference("site_id", "sites").reference("page_type_id", "page_types")
                .optionalReference("template_id", "templates").optionalReference("structure_id", "content_structures")
                .referenceOr("author_id", "users", ctx.actorId())
                .laterReference("parent_page_id", "pages", "pages");
        reader.forEachRow("pages.ndjson", pages::row);
        pages.finish();
        reader.forEachRow("page-translations.ndjson",
                tables.into("page_translations").naturalKey("page_id", "locale").reference("page_id", "pages")::row);

        reader.forEachRow("contents.ndjson", tables.into("contents")
                .reference("site_id", "sites").reference("page_id", "pages")
                .reference("structure_id", "content_structures").optionalReference("template_id", "content_templates")
                .referenceOr("author_id", "users", ctx.actorId())::row);
        reader.forEachRow("content-translations.ndjson",
                tables.into("content_translations").naturalKey("content_id", "locale").reference("content_id", "contents")::row);
        return tables.report(DESCRIPTOR.moduleId());
    }

    private static void restoreRows(BackupReader reader, String file, RestoreTables.Import target) throws IOException {
        reader.readRows(file).forEach(target::row);
    }

    /** Los respaldos anteriores no incluían las organizaciones: el sitio pasa a la principal de esta instancia. */
    private void useExistingOrganization(RestoreContext ctx, RestoreTables tables, Map<String, Object> site) {
        UUID archived = RestoreTables.uuid(site.get("organization_id"));
        if (archived == null || tables.resolve("organizations", archived) != null) return;
        jdbc.queryForList("SELECT id FROM organizations WHERE instance_id = ? ORDER BY created_at, id LIMIT 1",
                UUID.class, ctx.instanceId()).forEach(id -> {
            ctx.ids().put("organizations", archived, id);
            tables.warn("El respaldo no incluye la organización de los sitios: se usa la principal de esta instancia");
        });
    }

    /** Un dominio solo puede pertenecer a un sitio de toda la plataforma. */
    private void clearTakenDomain(RestoreContext ctx, RestoreTables tables, Map<String, Object> site) {
        String domain = RestoreTables.text(site.get("domain"));
        if (domain == null) return;
        Boolean taken = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM sites WHERE domain = ? "
                        + "AND NOT (instance_id = ? AND (id = ? OR code = ?)))", Boolean.class,
                domain, ctx.instanceId(), RestoreTables.uuid(site.get("id")), RestoreTables.text(site.get("code")));
        if (Boolean.TRUE.equals(taken)) {
            site.put("domain", null);
            tables.warn("Sitios restaurados sin su dominio: ya lo usa otro sitio");
        }
    }

    /**
     * La ruta decide de quién es el archivo y su extensión, cómo se sirve: ambas se comprueban, y el contenido debe
     * corresponder a la extensión, igual que al subirlo.
     */
    private void restoreMedia(RestoreContext ctx, BackupReader reader, RestoreTables tables) throws IOException {
        Pattern ownPath = Pattern.compile(ctx.instanceId() + "/\\d{4}/\\d{2}/[a-f0-9-]{36}\\.([a-z0-9]{2,5})");
        RestoreTables.Import media = tables.into("cms_media").naturalKey("url").reference("site_id", "sites");
        List<String> written = new ArrayList<>();
        if (!ctx.dryRun() && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) written.forEach(storage::delete);
                }
            });
        }
        reader.forEachRow("media-metadata.ndjson", row -> {
            String archivedPath = RestoreTables.text(row.get("storage_path"));
            String path = ctx.ids().rewrite(archivedPath);
            Matcher matcher = path == null ? null : ownPath.matcher(path);
            CmsMediaService.FileKind kind = matcher != null && matcher.matches() ? kindOf(matcher.group(1)) : null;
            if (kind == null) {
                tables.skip("Archivos multimedia omitidos: ruta o formato no admitido");
                return;
            }
            boolean stored = storage.enabled() && storage.exists(path);
            byte[] bytes = stored ? null : reader.readMedia(archivedPath).orElse(null);
            if (bytes != null && CmsMediaService.detectFile("archivo." + kind.ext, bytes) != kind) {
                tables.skip("Archivos multimedia omitidos: su contenido no corresponde a su formato");
                return;
            }
            boolean unavailable = !stored && (bytes == null || !storage.enabled());
            if (unavailable && tables.resolve("cms_media", RestoreTables.uuid(row.get("id"))) != null) {
                tables.skip("Archivos multimedia sin cambios: el respaldo no trae el archivo");   // no romper el actual
                return;
            }
            if (unavailable) {
                tables.warn("Archivos multimedia que no están en el respaldo ni en el almacenamiento: habrá que subirlos de nuevo");
            }
            row.put("url", CmsMediaService.URL_PREFIX + path);
            row.put("mime_type", kind.mime);
            row.put("media_type", kind.mediaType.name());
            if (media.row(row) != null && bytes != null && storage.enabled() && !ctx.dryRun()) {
                storage.put(path, bytes, kind.mime);
                written.add(path);
            }
        });
    }

    private static CmsMediaService.FileKind kindOf(String extension) {
        return Arrays.stream(CmsMediaService.FileKind.values())
                .filter(k -> k.ext.equals(extension)).findFirst().orElse(null);
    }

    private static void writeNdjson(BackupWriter writer, String path, List<Map<String, Object>> rows) throws IOException {
        try (BackupWriter.NdjsonRecordWriter ndjson = writer.openNdjson(path)) {
            for (Map<String, Object> row : rows) {
                ndjson.writeRecord(normalizeRow(row));
            }
        }
    }

    private static List<Map<String, Object>> normalizeRows(List<Map<String, Object>> rows) {
        return rows.stream().map(CmsBackupContribution::normalizeRow).toList();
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
