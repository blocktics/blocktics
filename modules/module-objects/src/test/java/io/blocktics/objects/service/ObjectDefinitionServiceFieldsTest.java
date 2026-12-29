package io.blocktics.objects.service;

import io.blocktics.objects.repository.ObjectDefinitionRepository;
import io.blocktics.objects.repository.ObjectRelationshipRepository;
import io.blocktics.platform.api.PlatformAPI;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;

@ExtendWith(MockitoExtension.class)
class ObjectDefinitionServiceFieldsTest {

    @Mock private ObjectDefinitionRepository definitionRepository;
    @Mock private ObjectRelationshipRepository relationshipRepository;
    @Mock private JdbcTemplate jdbcTemplate;
    @Mock private PlatformAPI platformAPI;

    private ObjectDefinitionService service;

    @BeforeEach
    void setUp() {
        service = new ObjectDefinitionService(definitionRepository, relationshipRepository,
            new ObjectSchemaManager(jdbcTemplate), platformAPI);
    }

    @Test
    void keepsRepeatableSubFields() {
        List<Map<String, Object>> fields = service.parseAndValidateFields("""
            [ { "label": "Variantes", "name": "variantes", "type": "repeatable",
                "fields": [ { "label": "Nombre" }, { "name": "precio", "label": "Precio", "type": "number" } ] } ]
            """);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> sub = (List<Map<String, Object>>) fields.get(0).get("fields");
        assertThat(sub).extracting(m -> m.get("name")).containsExactly("nombre", "precio");
        assertThat(sub).extracting(m -> m.get("type")).containsExactly("text", "number");
    }

    @Test
    void rejectsNestedRepeatableAndUnsafeSubFieldNames() {
        assertThatThrownBy(() -> service.parseAndValidateFields("""
            [ { "label": "A", "type": "repeatable", "fields": [ { "name": "b", "label": "B", "type": "repeatable" } ] } ]
            """)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.parseAndValidateFields("""
            [ { "label": "A", "type": "repeatable", "fields": [ { "name": "x'); DROP", "label": "X" } ] } ]
            """)).isInstanceOf(IllegalArgumentException.class);
    }
}
