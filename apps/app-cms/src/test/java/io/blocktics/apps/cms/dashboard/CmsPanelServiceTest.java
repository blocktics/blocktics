package io.blocktics.apps.cms.dashboard;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class CmsPanelServiceTest {

    @Test
    void withoutVisibleSitesNothingIsQueried() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        CmsPanelService service = new CmsPanelService(jdbc);
        assertThat(service.visits(UUID.randomUUID(), List.of()).isEmpty()).isTrue();
        assertThat(service.recentEdits(UUID.randomUUID(), List.of(), List.of(), false, 6)).isEmpty();
        verifyNoInteractions(jdbc);
    }

    @Test
    void barsCoverEveryDayAndScaleToThePeak() {
        LocalDate from = LocalDate.of(2026, 12, 1);
        List<CmsPanelService.DayBar> bars = CmsPanelService.bars(from, Map.of(from, 10L, from.plusDays(1), 5L));
        assertThat(bars).hasSize(CmsPanelService.DAYS);
        assertThat(bars.get(0).height()).isEqualTo("100.00%");
        assertThat(bars.get(1).height()).isEqualTo("50.00%");
        assertThat(bars.get(1).y()).isEqualTo("50.00%");
        assertThat(bars.get(2).height()).isEqualTo("0.00%");
    }

    @Test
    void changeNeedsAPreviousPeriod() {
        assertThat(CmsPanelService.changePercent(150, 100)).isEqualTo(50);
        assertThat(CmsPanelService.changePercent(50, 100)).isEqualTo(-50);
        assertThat(CmsPanelService.changePercent(50, 0)).isNull();
    }

    @Test
    void relativeTimeUsesTheCalendarDayInBogota() {
        Instant now = Instant.parse("2026-12-28T15:00:00Z"); // 10:00 en Bogotá
        assertThat(CmsPanelService.relative(now.minusSeconds(20), now)).isEqualTo("hace un momento");
        assertThat(CmsPanelService.relative(now.minusSeconds(300), now)).isEqualTo("hace 5 min");
        assertThat(CmsPanelService.relative(Instant.parse("2026-12-28T12:00:00Z"), now)).isEqualTo("hace 3 h");
        assertThat(CmsPanelService.relative(Instant.parse("2026-12-28T03:00:00Z"), now)).isEqualTo("ayer");
        assertThat(CmsPanelService.relative(Instant.parse("2025-11-05T15:00:00Z"), now)).contains("2025");
    }
}
