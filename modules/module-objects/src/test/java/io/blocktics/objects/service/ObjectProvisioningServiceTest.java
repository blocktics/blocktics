package io.blocktics.objects.service;

import io.blocktics.objects.domain.ObjectDefinition;
import io.blocktics.objects.domain.ObjectRelationship;
import io.blocktics.objects.repository.ObjectDefinitionRepository;
import io.blocktics.objects.repository.ObjectRelationshipRepository;
import io.blocktics.platform.api.ObjectProvisioningAPI;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ObjectProvisioningServiceTest {

    @Mock private ObjectDefinitionRepository definitionRepository;
    @Mock private ObjectRelationshipRepository relationshipRepository;
    @Mock private ObjectDefinitionService definitionService;
    @Mock private ObjectEntryService entryService;

    private ObjectProvisioningService service;
    private final UUID instanceId = UUID.randomUUID();
    private final UUID siteId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new ObjectProvisioningService(definitionRepository, relationshipRepository, definitionService, entryService);
        lenient().when(definitionService.normalizeObjectCode(anyString()))
            .thenAnswer(inv -> inv.getArgument(0, String.class).trim().toLowerCase());
        lenient().when(definitionService.normalizeRelationshipName(any(), any()))
            .thenAnswer(inv -> inv.getArgument(0) != null ? inv.getArgument(0) : inv.getArgument(1, String.class).toLowerCase());
    }

    private static ObjectDefinition def(String code, boolean published) {
        ObjectDefinition d = new ObjectDefinition();
        ReflectionTestUtils.setField(d, "id", UUID.randomUUID());
        d.setCode(code);
        d.setName(code);
        d.setStatus(published ? ObjectDefinition.ObjectStatus.PUBLISHED : ObjectDefinition.ObjectStatus.DRAFT);
        return d;
    }

    @Test
    void createsAndPublishesMissingObjectInGivenInstance() {
        ObjectDefinition created = def("producto", false);
        when(definitionRepository.findByInstanceIdAndCode(instanceId, "producto")).thenReturn(Optional.empty());
        when(definitionService.createInInstance(eq(instanceId), any(), anyString())).thenReturn(created);

        ObjectProvisioningAPI.ObjectProvisionResult result = service.ensureObject(instanceId, siteId,
            new ObjectProvisioningAPI.ObjectSpec("Producto", "Producto", "Productos", null,
                List.of(Map.of("name", "nombre", "label", "Nombre"))));

        assertThat(result.created()).isTrue();
        assertThat(result.published()).isTrue();
        ArgumentCaptor<ObjectDefinition> form = ArgumentCaptor.forClass(ObjectDefinition.class);
        verify(definitionService).createInInstance(eq(instanceId), form.capture(), contains("\"nombre\""));
        assertThat(form.getValue().getSiteId()).isEqualTo(siteId);
        assertThat(form.getValue().getPluralName()).isEqualTo("Productos");
        verify(definitionService).publishInInstance(instanceId, created.getId());
    }

    @Test
    void siteScopeIsAppliedOnCreateAndOnExistingObjects() {
        ObjectDefinition created = def("pedido", false);
        when(definitionRepository.findByInstanceIdAndCode(instanceId, "pedido")).thenReturn(Optional.empty());
        when(definitionService.createInInstance(eq(instanceId), any(), anyString())).thenReturn(created);

        service.ensureObject(instanceId, siteId, new ObjectProvisioningAPI.ObjectSpec("pedido", "Pedido", null, null, List.of(), true));

        ArgumentCaptor<ObjectDefinition> form = ArgumentCaptor.forClass(ObjectDefinition.class);
        verify(definitionService).createInInstance(eq(instanceId), form.capture(), anyString());
        assertThat(form.getValue().isSiteScoped()).isTrue();

        ObjectDefinition existing = def("producto", true);
        when(definitionRepository.findByInstanceIdAndCode(instanceId, "producto")).thenReturn(Optional.of(existing));
        service.ensureObject(instanceId, siteId, new ObjectProvisioningAPI.ObjectSpec("producto", "Producto", null, null, List.of(), true));
        verify(definitionService).enableSiteScopeInInstance(instanceId, existing.getId());
    }

    @Test
    void adminViewIsOfferedOnCreateAndOnExistingObjects() {
        Map<String, Object> view = Map.of("list", "cards");
        ObjectDefinition created = def("pedido", false);
        when(definitionRepository.findByInstanceIdAndCode(instanceId, "pedido")).thenReturn(Optional.empty());
        when(definitionService.createInInstance(eq(instanceId), any(), anyString())).thenReturn(created);
        service.ensureObject(instanceId, siteId, new ObjectProvisioningAPI.ObjectSpec("pedido", "Pedido", null, null, List.of(), false, view));
        verify(definitionService).initAdminViewInInstance(instanceId, created.getId(), view);

        ObjectDefinition existing = def("producto", true);
        when(definitionRepository.findByInstanceIdAndCode(instanceId, "producto")).thenReturn(Optional.of(existing));
        service.ensureObject(instanceId, siteId, new ObjectProvisioningAPI.ObjectSpec("producto", "Producto", null, null, List.of(), false, view));
        verify(definitionService).initAdminViewInInstance(instanceId, existing.getId(), view);
    }

    @Test
    void existingPublishedObjectOnlyGetsMissingFields() {
        ObjectDefinition existing = def("producto", true);
        when(definitionRepository.findByInstanceIdAndCode(instanceId, "producto")).thenReturn(Optional.of(existing));
        when(definitionService.addMissingFieldsInInstance(eq(instanceId), eq(existing.getId()), anyString()))
            .thenReturn(List.of("destacado"));

        ObjectProvisioningAPI.ObjectProvisionResult result = service.ensureObject(instanceId, siteId,
            new ObjectProvisioningAPI.ObjectSpec("producto", "Producto", null, null,
                List.of(Map.of("name", "destacado", "label", "Destacado", "type", "boolean"))));

        assertThat(result.created()).isFalse();
        assertThat(result.published()).isFalse();
        assertThat(result.fieldsAdded()).containsExactly("destacado");
        verify(definitionService, never()).createInInstance(any(), any(), any());
        verify(definitionService, never()).publishInInstance(any(), any());
    }

    @Test
    void relationshipIsCreatedOnceByName() {
        ObjectDefinition pedido = def("pedido", true);
        ObjectDefinition producto = def("producto", true);
        when(definitionRepository.findByInstanceIdAndCode(instanceId, "pedido")).thenReturn(Optional.of(pedido));
        when(definitionRepository.findByInstanceIdAndCode(instanceId, "producto")).thenReturn(Optional.of(producto));
        when(relationshipRepository.existsBySourceObjectIdAndName(pedido.getId(), "productos")).thenReturn(false, true);

        ObjectProvisioningAPI.RelationshipSpec spec =
            new ObjectProvisioningAPI.RelationshipSpec("pedido", "producto", "productos", "Productos", "MANY_TO_MANY");
        assertThat(service.ensureRelationship(instanceId, spec)).isTrue();
        assertThat(service.ensureRelationship(instanceId, spec)).isFalse();

        verify(definitionService, times(1)).addRelationshipInInstance(instanceId, pedido.getId(), producto.getId(),
            "Productos", "productos", ObjectRelationship.RelationshipType.MANY_TO_MANY);
    }

    @Test
    void seedsOnlyEntriesWhoseKeyIsMissing() {
        when(entryService.findFirstByField(instanceId, "producto", "sku", "P-1")).thenReturn(Optional.of(Map.of("sku", "P-1")));
        when(entryService.findFirstByField(instanceId, "producto", "sku", "P-2")).thenReturn(Optional.empty());

        int inserted = service.seedEntries(instanceId, siteId, "producto", "sku", List.of(
            Map.of("sku", "P-1", "nombre", "Torta"),
            Map.of("sku", "P-2", "nombre", "Cupcakes"),
            Map.of("sku", "P-2", "nombre", "Duplicado en el archivo")));

        assertThat(inserted).isEqualTo(1);
        verify(entryService, times(1)).createEntry(eq(instanceId), eq(siteId), isNull(), eq("producto"), argThat(m -> "P-2".equals(m.get("sku"))));
    }

    @Test
    void seedsWithoutKeyOnlyWhenObjectIsEmpty() {
        when(entryService.countEntries(instanceId, "producto")).thenReturn(4L);
        assertThat(service.seedEntries(instanceId, siteId, "producto", null, List.of(Map.of("nombre", "Torta")))).isZero();
        verify(entryService, never()).createEntry(any(), any(), any(), any(), any());
    }

    @Test
    void entryWithoutKeyValueFailsClearly() {
        assertThatThrownBy(() -> service.seedEntries(instanceId, siteId, "producto", "sku", List.of(Map.of("nombre", "Sin SKU"))))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("keyField");
    }
}
