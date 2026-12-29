package io.blocktics.apps.cms.visits;

import io.blocktics.platform.api.DashboardDataProvider.AggregateQuery;
import io.blocktics.platform.api.DashboardDataProvider.Filter;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class VisitDashboardDataProviderTest {

    private final VisitDashboardDataProvider provider = new VisitDashboardDataProvider(mock(NamedParameterJdbcTemplate.class));

    @Test
    void countSumsViewsAndSumAcceptsViewsOrVisitors() {
        assertThat(VisitDashboardDataProvider.metricExpr(null, null)).isEqualTo("SUM(v.views)");
        assertThat(VisitDashboardDataProvider.metricExpr("count", null)).isEqualTo("SUM(v.views)");
        assertThat(VisitDashboardDataProvider.metricExpr("sum", "visitors")).isEqualTo("SUM(v.visitors)");
        assertThatThrownBy(() -> VisitDashboardDataProvider.metricExpr("sum", "page")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> VisitDashboardDataProvider.metricExpr("avg", "views")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsUnknownFieldsAndOtherDateFields() {
        UUID i = UUID.randomUUID();
        assertThatThrownBy(() -> provider.aggregate(i, null, new AggregateQuery("paginas", "count", null, "ip",
            List.of(), null, null, null, 10, null))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> provider.aggregate(i, null, new AggregateQuery("paginas", "count", null, null,
            List.of(new Filter("views'; drop", "1")), null, null, null, 10, null))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> provider.aggregate(i, null, new AggregateQuery("paginas", "count", null, null,
            List.of(), "created_at", null, null, 10, null))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> provider.aggregate(i, null, new AggregateQuery("otra", "count", null, null,
            List.of(), null, null, null, 10, null))).isInstanceOf(IllegalArgumentException.class);
    }
}
