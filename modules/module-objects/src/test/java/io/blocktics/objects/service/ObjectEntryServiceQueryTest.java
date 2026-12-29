package io.blocktics.objects.service;

import io.blocktics.objects.domain.ObjectDefinition;
import io.blocktics.objects.repository.ObjectDefinitionRepository;
import io.blocktics.objects.repository.ObjectRelationshipRepository;
import io.blocktics.platform.api.ObjectDataAPI;
import io.blocktics.platform.api.PlatformAPI;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ObjectEntryServiceQueryTest {

    @Mock private ObjectDefinitionRepository definitionRepository;
    @Mock private ObjectRelationshipRepository relationshipRepository;
    @Mock private JdbcTemplate ddlJdbc;
    @Mock private NamedParameterJdbcTemplate jdbc;
    @Mock private PlatformAPI platformAPI;

    private ObjectEntryService service;
    private final UUID instanceId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new ObjectEntryService(definitionRepository, relationshipRepository,
            new ObjectSchemaManager(ddlJdbc), jdbc, platformAPI);
        ObjectDefinition def = new ObjectDefinition();
        def.setInstanceId(instanceId);
        def.setCode("producto");
        def.setName("Producto");
        def.setTableName("obj_abcd1234_ef567890abcd");
        def.setStatus(ObjectDefinition.ObjectStatus.PUBLISHED);
        def.setFields(List.of(
            Map.of("name", "nombre", "label", "Nombre", "type", "text"),
            Map.of("name", "marca", "label", "Marca", "type", "select"),
            Map.of("name", "orden", "label", "Orden", "type", "number"),
            Map.of("name", "activo", "label", "Activo", "type", "boolean"),
            Map.of("name", "variantes", "label", "Variantes", "type", "repeatable"),
            Map.of("name", "fecha_entrega", "label", "Fecha de entrega", "type", "date")
        ));
        lenient().when(definitionRepository.findByInstanceIdAndCode(instanceId, "producto")).thenReturn(Optional.of(def));
    }

    @Test
    void buildsParameterizedFiltersSortAndPageWithExplicitInstance() {
        when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(25L);
        when(jdbc.queryForList(anyString(), any(SqlParameterSource.class))).thenReturn(List.of(Map.of("nombre", "Torta")));

        ObjectDataAPI.EntryPage page = service.queryEntries(instanceId, "producto", new ObjectDataAPI.EntryQuery(
            "torta",
            List.of(new ObjectDataAPI.EntryFilter("marca", "Kiosco"),
                    new ObjectDataAPI.EntryFilter("orden", "3"),
                    new ObjectDataAPI.EntryFilter("activo", "true"),
                    new ObjectDataAPI.EntryFilter("nombre", " ")),   // vacío: se ignora
            "orden", true, 2, 10));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbc).queryForList(sql.capture(), params.capture());
        assertThat(sql.getValue())
            .contains("WHERE instance_id = :instanceId")
            .contains("ILIKE :q")
            .contains("LOWER(TRIM(CAST(marca AS TEXT))) = LOWER(:f0)")
            .contains("orden = :f1")
            .contains("COALESCE(activo, FALSE) = :f2")
            .doesNotContain(":f3")
            .contains("ORDER BY orden ASC NULLS LAST, created_at DESC, id")
            .contains("LIMIT :limit OFFSET :offset")
            .doesNotContain("Kiosco");
        MapSqlParameterSource p = (MapSqlParameterSource) params.getValue();
        assertThat(p.getValue("instanceId")).isEqualTo(instanceId);
        assertThat(p.getValue("f0")).isEqualTo("Kiosco");
        assertThat(p.getValue("f1")).isEqualTo(new BigDecimal("3"));
        assertThat(p.getValue("f2")).isEqualTo(true);
        assertThat(p.getValue("limit")).isEqualTo(10);
        assertThat(p.getValue("offset")).isEqualTo(20L);

        assertThat(page.total()).isEqualTo(25);
        assertThat(page.totalPages()).isEqualTo(3);
        assertThat(page.page()).isEqualTo(2);
        verifyNoInteractions(platformAPI);   // no depende del usuario autenticado
    }

    @Test
    void siteScopedObjectFiltersBySiteAndGlobalViewDoesNot() {
        definitionRepository.findByInstanceIdAndCode(instanceId, "producto").orElseThrow().setSiteScoped(true);
        UUID siteId = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(0L);
        when(jdbc.queryForList(anyString(), any(SqlParameterSource.class))).thenReturn(List.of());
        ObjectDataAPI.EntryQuery q = new ObjectDataAPI.EntryQuery(null, List.of(), null, false, 0, 10);

        service.queryEntries(instanceId, siteId, "producto", q);
        service.queryEntries(instanceId, null, "producto", q);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbc, times(2)).queryForList(sql.capture(), params.capture());
        assertThat(sql.getAllValues().get(0)).contains("AND site_id = :siteId");
        assertThat(((MapSqlParameterSource) params.getAllValues().get(0)).getValue("siteId")).isEqualTo(siteId);
        assertThat(sql.getAllValues().get(1)).doesNotContain("site_id");
    }

    @Test
    void siteItemFieldAlsoReadsEntriesOfOtherSitesThatNameThisOne() {
        ObjectDefinition def = definitionRepository.findByInstanceIdAndCode(instanceId, "producto").orElseThrow();
        def.setSiteScoped(true);
        def.setFields(List.of(
            Map.of("name", "nombre", "label", "Nombre", "type", "text"),
            Map.of("name", "items", "label", "Productos", "type", "repeatable",
                "fields", List.of(Map.of("name", "marca", "label", "Marca", "type", "text")))));
        UUID siteId = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(0L);
        when(jdbc.queryForList(anyString(), any(SqlParameterSource.class))).thenReturn(List.of());
        ObjectDataAPI.EntryQuery q = new ObjectDataAPI.EntryQuery(null, List.of(), null, false, 0, 10);

        service.queryEntries(instanceId, siteId, "producto", q, "items.marca", "kiosco");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbc).queryForList(sql.capture(), params.capture());
        assertThat(sql.getValue())
            .contains("AND (site_id = :siteId OR EXISTS (SELECT 1 FROM jsonb_array_elements(")
            .contains("LOWER(it.el ->> :itemSiteField) = LOWER(:itemSiteCode)")
            .doesNotContain("kiosco");
        MapSqlParameterSource p = (MapSqlParameterSource) params.getValue();
        assertThat(p.getValue("siteId")).isEqualTo(siteId);
        assertThat(p.getValue("itemSiteField")).isEqualTo("marca");
        assertThat(p.getValue("itemSiteCode")).isEqualTo("kiosco");

        assertThatThrownBy(() -> service.queryEntries(instanceId, siteId, "producto", q, "items.precio", "kiosco"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.queryEntries(instanceId, siteId, "producto", q, "nombre", "kiosco"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.queryEntries(instanceId, siteId, "producto", q, "items.marca'; --", "kiosco"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void siteItemFieldWithoutSiteIsTheGlobalQuery() {
        when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(0L);
        when(jdbc.queryForList(anyString(), any(SqlParameterSource.class))).thenReturn(List.of());
        definitionRepository.findByInstanceIdAndCode(instanceId, "producto").orElseThrow().setSiteScoped(true);

        service.queryEntries(instanceId, null, "producto", new ObjectDataAPI.EntryQuery(null, List.of(), null, false, 0, 10),
            "items.marca", "kiosco");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForList(sql.capture(), any(SqlParameterSource.class));
        assertThat(sql.getValue()).doesNotContain("site_id").doesNotContain("jsonb");
    }

    @Test
    void instanceWideObjectIgnoresSite() {
        when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(0L);
        when(jdbc.queryForList(anyString(), any(SqlParameterSource.class))).thenReturn(List.of());

        service.queryEntries(instanceId, UUID.randomUUID(), "producto", new ObjectDataAPI.EntryQuery(null, List.of(), null, false, 0, 10));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForList(sql.capture(), any(SqlParameterSource.class));
        assertThat(sql.getValue()).doesNotContain("site_id");
    }

    @Test
    void siteScopedDetailOnlyFindsEntriesOfTheSite() {
        definitionRepository.findByInstanceIdAndCode(instanceId, "producto").orElseThrow().setSiteScoped(true);
        UUID siteId = UUID.randomUUID();
        when(jdbc.queryForList(anyString(), any(SqlParameterSource.class))).thenReturn(List.of());

        assertThat(service.getEntry(instanceId, siteId, "producto", UUID.randomUUID())).isEmpty();

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForList(sql.capture(), any(SqlParameterSource.class));
        assertThat(sql.getValue()).contains("WHERE id = :id AND instance_id = :instanceId AND site_id = :siteId");
    }

    @Test
    void defaultsToNewestFirstAndClampsPageSize() {
        when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(0L);
        when(jdbc.queryForList(anyString(), any(SqlParameterSource.class))).thenReturn(List.of());

        ObjectDataAPI.EntryPage page = service.queryEntries(instanceId, "producto",
            new ObjectDataAPI.EntryQuery(null, null, null, false, -1, 5000));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForList(sql.capture(), any(SqlParameterSource.class));
        assertThat(sql.getValue()).contains("ORDER BY created_at DESC, id");
        assertThat(page.size()).isEqualTo(ObjectDataAPI.MAX_PAGE_SIZE);
        assertThat(page.page()).isZero();
        assertThat(page.totalPages()).isEqualTo(1);
    }

    @Test
    void rejectsUnknownOrRepeatableFieldsInFiltersAndSort() {
        assertThatThrownBy(() -> service.queryEntries(instanceId, "producto", new ObjectDataAPI.EntryQuery(
                null, List.of(new ObjectDataAPI.EntryFilter("precio", "1")), null, false, 0, 10)))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no existe");
        assertThatThrownBy(() -> service.queryEntries(instanceId, "producto", new ObjectDataAPI.EntryQuery(
                null, List.of(new ObjectDataAPI.EntryFilter("variantes", "x")), null, false, 0, 10)))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("repetible");
        assertThatThrownBy(() -> service.queryEntries(instanceId, "producto", new ObjectDataAPI.EntryQuery(
                null, List.of(new ObjectDataAPI.EntryFilter("marca; DROP TABLE x", "1")), null, false, 0, 10)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.queryEntries(instanceId, "producto", new ObjectDataAPI.EntryQuery(
                null, List.of(), "id; DROP TABLE x", false, 0, 10)))
            .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(jdbc);
    }

    @Test
    void invalidNumericFilterValueMatchesNothingInsteadOfFailing() {
        when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(0L);
        when(jdbc.queryForList(anyString(), any(SqlParameterSource.class))).thenReturn(List.of());

        service.queryEntries(instanceId, "producto", new ObjectDataAPI.EntryQuery(
            null, List.of(new ObjectDataAPI.EntryFilter("orden", "abc")), "created_at", true, 0, 10));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForList(sql.capture(), any(SqlParameterSource.class));
        assertThat(sql.getValue()).contains("AND FALSE").contains("ORDER BY created_at ASC NULLS LAST");
    }

    @Test
    void adminSearchAddsDateRangeOnDateField() {
        when(platformAPI.currentTenant()).thenReturn(new io.blocktics.platform.api.TenantContext(instanceId, "x", null));
        when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(1L);
        when(jdbc.queryForList(anyString(), any(SqlParameterSource.class))).thenReturn(List.of());

        service.searchAdmin("producto", null, new ObjectDataAPI.EntryQuery(null, List.of(), null, false, 0, 20),
            "fecha_entrega", java.time.LocalDate.of(2026, 12, 14), java.time.LocalDate.of(2026, 12, 20));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbc).queryForList(sql.capture(), params.capture());
        assertThat(sql.getValue()).contains("fecha_entrega >= :dateFrom").contains("fecha_entrega <= :dateTo");
        assertThat(params.getValue().getValue("dateFrom")).isEqualTo(java.sql.Date.valueOf("2026-12-14"));
    }

    @Test
    void adminSearchRejectsDateRangeOnNonDateField() {
        when(platformAPI.currentTenant()).thenReturn(new io.blocktics.platform.api.TenantContext(instanceId, "x", null));
        assertThatThrownBy(() -> service.searchAdmin("producto", null,
            new ObjectDataAPI.EntryQuery(null, List.of(), null, false, 0, 20),
            "nombre", java.time.LocalDate.of(2026, 12, 14), null))
            .isInstanceOf(IllegalArgumentException.class);
        verify(jdbc, never()).queryForList(anyString(), any(SqlParameterSource.class));
    }
}
