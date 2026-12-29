package io.blocktics.objects.service;

import io.blocktics.objects.domain.ObjectDefinition;
import io.blocktics.objects.domain.ObjectRelationship;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ObjectSchemaManagerTest {

    @Mock private JdbcTemplate jdbcTemplate;
    private ObjectSchemaManager schemaManager;

    @BeforeEach
    void setUp() {
        schemaManager = new ObjectSchemaManager(jdbcTemplate);
    }

    @Test
    void rejectsSqlInjectionAndReservedColumns() {
        assertThatThrownBy(() -> schemaManager.requireSafeIdentifier("obj_test; DROP TABLE users;--", "table"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> schemaManager.requireSafeColumnName("instance_id"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("reservado");
    }

    @Test
    void buildsGenericImmutableIdentifiers() {
        UUID instanceId = UUID.fromString("12345678-aaaa-bbbb-cccc-1234567890ab");

        String table1 = schemaManager.buildTableName(instanceId);
        String table2 = schemaManager.buildTableName(instanceId);
        assertThat(table1).matches("^obj_12345678_[0-9a-f]{12}$");
        assertThat(table1).isNotEqualTo(table2);

        String fk = schemaManager.buildFkColumnName();
        assertThat(fk).matches("^fk_[0-9a-f]{12}_id$");

        String joinTable = schemaManager.buildJoinTableName(instanceId);
        assertThat(joinTable).matches("^obj_rel_12345678_[0-9a-f]{12}$");
    }

    @Test
    void publishTable_generatesCreateTableAddColumnsAndTableComment() {
        UUID instanceId = UUID.randomUUID();
        ObjectDefinition def = new ObjectDefinition();
        def.setInstanceId(instanceId);
        def.setName("Paciente's Record");
        def.setCode("paciente");
        def.setTableName(schemaManager.buildTableName(instanceId));
        def.setFields(List.of(
            Map.of("name", "nombre", "label", "Nombre", "type", "text"),
            Map.of("name", "edad", "label", "Edad", "type", "number"),
            Map.of("name", "activo", "label", "Activo", "type", "boolean")
        ));

        schemaManager.publishTable(def);

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, atLeast(6)).execute(sqlCaptor.capture());
        List<String> executed = sqlCaptor.getAllValues();

        assertThat(executed.get(0)).contains("CREATE TABLE IF NOT EXISTS " + def.getTableName());
        assertThat(executed.get(0)).contains("instance_id UUID         NOT NULL");
        assertThat(executed).anyMatch(s -> s.contains("ADD COLUMN IF NOT EXISTS nombre VARCHAR(500)"));
        assertThat(executed).anyMatch(s -> s.contains("ADD COLUMN IF NOT EXISTS edad NUMERIC(19,4)"));
        assertThat(executed).anyMatch(s -> s.contains("ADD COLUMN IF NOT EXISTS activo BOOLEAN DEFAULT FALSE"));
        assertThat(executed).anyMatch(s -> s.equals(
            "COMMENT ON TABLE " + def.getTableName() + " IS 'Objeto: Paciente''s Record (code: paciente)'"
        ));
    }

    @Test
    void applyRelationship_generatesFkForOneToManyAndJoinTableForManyToMany() {
        UUID instanceId = UUID.randomUUID();
        ObjectDefinition source = new ObjectDefinition();
        source.setName("Paciente");
        source.setCode("paciente");
        source.setTableName(schemaManager.buildTableName(instanceId));

        ObjectDefinition target = new ObjectDefinition();
        target.setName("Cita");
        target.setCode("cita");
        target.setTableName(schemaManager.buildTableName(instanceId));

        ObjectRelationship oneToMany = new ObjectRelationship();
        oneToMany.setLabel("Citas");
        oneToMany.setRelationshipType(ObjectRelationship.RelationshipType.ONE_TO_MANY);
        oneToMany.setFkColumnName(schemaManager.buildFkColumnName());

        schemaManager.applyRelationship(oneToMany, source, target);

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, times(3)).execute(sqlCaptor.capture());
        assertThat(sqlCaptor.getAllValues().get(0))
            .contains("ALTER TABLE " + target.getTableName() + " ADD COLUMN IF NOT EXISTS " + oneToMany.getFkColumnName() + " UUID REFERENCES " + source.getTableName() + "(id)");
        assertThat(sqlCaptor.getAllValues().get(2))
            .contains("COMMENT ON COLUMN " + target.getTableName() + "." + oneToMany.getFkColumnName());

        reset(jdbcTemplate);
        ObjectRelationship manyToMany = new ObjectRelationship();
        manyToMany.setLabel("Etiquetas");
        manyToMany.setRelationshipType(ObjectRelationship.RelationshipType.MANY_TO_MANY);
        manyToMany.setJoinTableName(schemaManager.buildJoinTableName(instanceId));

        schemaManager.applyRelationship(manyToMany, source, target);
        verify(jdbcTemplate, times(2)).execute(sqlCaptor.capture());
        List<String> joinSqls = sqlCaptor.getAllValues();
        assertThat(joinSqls.get(joinSqls.size() - 2)).contains("CREATE TABLE IF NOT EXISTS " + manyToMany.getJoinTableName());
        assertThat(joinSqls.get(joinSqls.size() - 1)).contains("COMMENT ON TABLE " + manyToMany.getJoinTableName());
    }
}
