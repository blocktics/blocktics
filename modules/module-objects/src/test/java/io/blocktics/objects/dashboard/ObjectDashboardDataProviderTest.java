package io.blocktics.objects.dashboard;

import io.blocktics.objects.domain.ObjectDefinition;
import io.blocktics.objects.repository.ObjectDefinitionRepository;
import io.blocktics.objects.service.ObjectSchemaManager;
import io.blocktics.platform.api.DashboardDataProvider;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ObjectDashboardDataProviderTest {

    private final UUID instanceId = UUID.randomUUID();
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final ObjectDefinitionRepository repo = mock(ObjectDefinitionRepository.class);
    private final ObjectDashboardDataProvider provider =
        new ObjectDashboardDataProvider(repo, new ObjectSchemaManager(mock(JdbcTemplate.class)), jdbc);

    ObjectDashboardDataProviderTest() {
        ObjectDefinition def = new ObjectDefinition();
        def.setInstanceId(instanceId);
        def.setCode("pedido");
        def.setName("Pedido");
        def.setTableName("obj_abcd1234_ef567890abcd");
        def.setStatus(ObjectDefinition.ObjectStatus.PUBLISHED);
        def.setSiteScoped(true);
        def.setFields(List.of(
            Map.of("name", "estado", "label", "Estado", "type", "select"),
            Map.of("name", "total", "label", "Total", "type", "number"),
            Map.of("name", "fecha_entrega", "label", "Fecha", "type", "date")));
        when(repo.findByInstanceIdAndCode(instanceId, "pedido")).thenReturn(Optional.of(def));
    }

    @Test
    void groupedSumBySiteWithFiltersAndPeriod() {
        when(jdbc.queryForList(anyString(), any(SqlParameterSource.class))).thenReturn(List.of(Map.of("k", "x", "v", 10)));
        UUID site = UUID.randomUUID();
        List<DashboardDataProvider.Bucket> out = provider.aggregate(instanceId, site, new DashboardDataProvider.AggregateQuery(
            "pedido", "sum", "total", "_site",
            List.of(new DashboardDataProvider.Filter("estado", "!cancelado")),
            "fecha_entrega", LocalDate.of(2026, 12, 15), LocalDate.of(2026, 12, 21), 5, "America/Bogota"));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForList(sql.capture(), any(SqlParameterSource.class));
        assertThat(sql.getValue())
            .contains("COALESCE(SUM(total), 0)")
            .contains("CAST(site_id AS TEXT) AS k")
            .contains("site_id = :siteId")
            .contains("NOT (LOWER(TRIM(CAST(estado AS TEXT))) = LOWER(:df0))")
            .contains("CAST(fecha_entrega AS DATE) >= :dateFrom")
            .contains("LIMIT :lim");
        assertThat(out).singleElement().satisfies(b -> assertThat(b.value()).isEqualByComparingTo("10"));
    }

    @Test
    void countByCreationDayUsesTimeZone() {
        when(jdbc.queryForList(anyString(), any(SqlParameterSource.class))).thenReturn(List.of());
        provider.aggregate(instanceId, null, new DashboardDataProvider.AggregateQuery(
            "pedido", "count", null, "_date:day", List.of(), "created_at", null, null, 30, "America/Bogota"));
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForList(sql.capture(), any(SqlParameterSource.class));
        assertThat(sql.getValue()).contains("DATE_TRUNC('day', (created_at AT TIME ZONE :tz)::date)").doesNotContain("site_id =");
    }

    @Test
    void rejectsUnknownFieldsAndSqlInjection() {
        assertThatThrownBy(() -> provider.aggregate(instanceId, null, new DashboardDataProvider.AggregateQuery(
            "pedido", "sum", "total; DROP TABLE x", null, List.of(), null, null, null, 5, null)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> provider.aggregate(instanceId, null, new DashboardDataProvider.AggregateQuery(
            "pedido", "count", null, "_date:year", List.of(), "fecha_entrega", null, null, 5, null)))
            .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(jdbc);
    }
}
