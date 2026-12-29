package io.blocktics.objects.service;

import io.blocktics.objects.domain.ObjectDefinition;
import io.blocktics.objects.domain.ObjectRelationship;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Motor DDL seguro para crear y evolucionar tablas físicas {@code obj_*} y relaciones
 * ({@code ONE_TO_MANY} con FK física y {@code MANY_TO_MANY} con tabla puente) en PostgreSQL.
 *
 * Todos los identificadores SQL son validados estrictamente contra whitelist antes de ejecutar DDL.
 */
@Component
public class ObjectSchemaManager {

    private static final Logger log = LoggerFactory.getLogger(ObjectSchemaManager.class);

    public static final Pattern SAFE_IDENTIFIER = Pattern.compile("^[a-z][a-z0-9_]{1,58}$");

    public static final Set<String> RESERVED_COLUMNS = Set.of(
        "id", "instance_id", "site_id", "status", "created_at", "updated_at", "created_by", "updated_by", "version"
    );

    private final JdbcTemplate jdbcTemplate;

    public ObjectSchemaManager(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Genera un nombre físico genérico e inmutable para la tabla del objeto: {@code obj_<tenant8>_<token12>}.
     * Desacopla el almacenamiento físico del nombre/código de negocio (evitando confusión al renombrar
     * y colisiones por truncamiento). El mapeo legible se mantiene en {@code object_definitions}.
     */
    public String buildTableName(UUID instanceId) {
        String shortTenant = shortHex(instanceId, 8);
        String token = shortHex(UUID.randomUUID(), 12);
        String table = "obj_" + shortTenant + "_" + token;
        return requireSafeIdentifier(table, "tableName");
    }

    /**
     * Genera un nombre genérico e inmutable para la columna FK de una relación 1:N: {@code fk_<token12>_id}.
     */
    public String buildFkColumnName() {
        String col = "fk_" + shortHex(UUID.randomUUID(), 12) + "_id";
        return requireSafeIdentifier(col, "fkColumnName");
    }

    /**
     * Genera un nombre genérico e inmutable para la tabla puente de una relación N:M: {@code obj_rel_<tenant8>_<token12>}.
     */
    public String buildJoinTableName(UUID instanceId) {
        String shortTenant = shortHex(instanceId, 8);
        String token = shortHex(UUID.randomUUID(), 12);
        String name = "obj_rel_" + shortTenant + "_" + token;
        return requireSafeIdentifier(name, "joinTableName");
    }

    /**
     * Crea la tabla física del objeto (si no existe) y agrega de forma aditiva todas sus columnas definidas.
     */
    public void publishTable(ObjectDefinition def) {
        String table = requireSafeIdentifier(def.getTableName(), "tableName");

        String createSql = """
            CREATE TABLE IF NOT EXISTS %s (
                id          UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
                instance_id UUID         NOT NULL,
                site_id     UUID,
                status      VARCHAR(50)  NOT NULL DEFAULT 'ACTIVE',
                created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
                updated_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
                created_by  UUID,
                updated_by  UUID
            )
            """.formatted(table);
        jdbcTemplate.execute(createSql);

        String idxName = truncateIdentifier("idx_" + table + "_inst");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS " + idxName + " ON " + table + " (instance_id)");
        if (def.isSiteScoped()) {
            String siteIdx = truncateIdentifier("idx_" + table + "_site");
            jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS " + siteIdx + " ON " + table + " (instance_id, site_id)");
        }

        List<Map<String, Object>> fields = def.getFields();
        if (fields != null) {
            for (Map<String, Object> field : fields) {
                String col = requireSafeColumnName(stringVal(field.get("name")));
                String pgType = toPostgresType(stringVal(field.get("type")));
                jdbcTemplate.execute("ALTER TABLE " + table + " ADD COLUMN IF NOT EXISTS " + col + " " + pgType);
            }
        }
        updateTableComment(def);
        log.info("Tabla física publicada/sincronizada para objeto '{}' ({}): {}", def.getName(), def.getCode(), table);
    }

    /**
     * Actualiza el comentario de metadatos en PostgreSQL para identificar la tabla genérica
     * con el nombre actual dado por el usuario.
     */
    public void updateTableComment(ObjectDefinition def) {
        String table = requireSafeIdentifier(def.getTableName(), "tableName");
        String displayName = stringVal(def.getName());
        String code = stringVal(def.getCode());
        String comment = "Objeto: " + (displayName.isEmpty() ? code : displayName)
            + (code.isEmpty() ? "" : " (code: " + code + ")");
        jdbcTemplate.execute("COMMENT ON TABLE " + table + " IS '" + escapeSqlLiteral(comment) + "'");
    }

    /**
     * Materializa una relación 1:N (columna FK en tabla destino) o N:M (tabla puente) en PostgreSQL.
     */
    public void applyRelationship(ObjectRelationship rel, ObjectDefinition source, ObjectDefinition target) {
        String sourceTable = requireSafeIdentifier(source.getTableName(), "sourceTable");
        String targetTable = requireSafeIdentifier(target.getTableName(), "targetTable");

        if (rel.getRelationshipType() == ObjectRelationship.RelationshipType.ONE_TO_MANY) {
            String fkCol = requireSafeIdentifier(rel.getFkColumnName(), "fkColumnName");
            jdbcTemplate.execute(
                "ALTER TABLE " + targetTable + " ADD COLUMN IF NOT EXISTS " + fkCol
                + " UUID REFERENCES " + sourceTable + "(id) ON DELETE SET NULL"
            );
            String idxName = truncateIdentifier("idx_" + targetTable + "_" + fkCol);
            jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS " + idxName + " ON " + targetTable + " (" + fkCol + ")");
            String fkComment = "Relación 1:N '" + stringVal(rel.getLabel()) + "' desde " + stringVal(source.getName())
                + " (" + stringVal(source.getCode()) + ")";
            jdbcTemplate.execute("COMMENT ON COLUMN " + targetTable + "." + fkCol + " IS '" + escapeSqlLiteral(fkComment) + "'");
            log.info("Relación 1:N aplicada en BD: {}.{} -> {}(id)", targetTable, fkCol, sourceTable);
        } else {
            String joinTable = requireSafeIdentifier(rel.getJoinTableName(), "joinTableName");
            String createJoin = """
                CREATE TABLE IF NOT EXISTS %s (
                    source_id UUID NOT NULL REFERENCES %s(id) ON DELETE CASCADE,
                    target_id UUID NOT NULL REFERENCES %s(id) ON DELETE CASCADE,
                    PRIMARY KEY (source_id, target_id)
                )
                """.formatted(joinTable, sourceTable, targetTable);
            jdbcTemplate.execute(createJoin);
            String joinComment = "Relación N:M '" + stringVal(rel.getLabel()) + "': "
                + stringVal(source.getName()) + " <-> " + stringVal(target.getName());
            jdbcTemplate.execute("COMMENT ON TABLE " + joinTable + " IS '" + escapeSqlLiteral(joinComment) + "'");
            log.info("Relación N:M aplicada en BD: tabla puente {}", joinTable);
        }
    }

    public String toPostgresType(String fieldType) {
        return switch (fieldType == null ? "text" : fieldType.toLowerCase(Locale.ROOT)) {
            case "textarea", "richtext" -> "TEXT";
            case "number" -> "NUMERIC(19,4)";
            case "date" -> "DATE";
            case "boolean" -> "BOOLEAN DEFAULT FALSE";
            case "image", "file" -> "VARCHAR(1000)";
            case "repeatable" -> "JSONB DEFAULT '[]'::jsonb";
            default -> "VARCHAR(500)"; // text, email, phone, select
        };
    }

    public String requireSafeColumnName(String name) {
        String clean = requireSafeIdentifier(name, "columnName");
        if (RESERVED_COLUMNS.contains(clean)) {
            throw new IllegalArgumentException("El nombre de campo '" + clean + "' está reservado por la plataforma.");
        }
        return clean;
    }

    public String requireSafeIdentifier(String identifier, String label) {
        if (identifier == null || !SAFE_IDENTIFIER.matcher(identifier).matches()) {
            throw new IllegalArgumentException("Identificador SQL inválido para " + label + ": '" + identifier + "'. Usa minúsculas, números y '_'.");
        }
        return identifier;
    }

    private String truncateIdentifier(String raw) {
        String clean = raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
        return clean.length() > 58 ? clean.substring(0, 58) : clean;
    }

    private String shortHex(UUID uuid, int length) {
        return uuid.toString().replace("-", "").substring(0, length).toLowerCase(Locale.ROOT);
    }

    private String escapeSqlLiteral(String raw) {
        if (raw == null) return "";
        return raw.replaceAll("[\\r\\n\\u0000]+", " ").replace("'", "''");
    }

    private String stringVal(Object obj) {
        return obj == null ? "" : obj.toString().trim();
    }
}
