package io.blocktics.monitoring.web;

import io.blocktics.monitoring.service.ActivityMonitor.ActivityDto;
import io.blocktics.monitoring.service.MonitoringService.AppActivityDto;
import io.blocktics.monitoring.service.MonitoringService.Level;
import io.blocktics.monitoring.service.MonitoringService.OverviewDto;
import io.blocktics.monitoring.service.ResourceReader.ResourcesDto;
import io.blocktics.monitoring.service.ResourceReader.ThreadsDto;
import io.blocktics.monitoring.service.ResourceReader.UsageDto;
import io.blocktics.monitoring.web.MonitoringCharts.BarDto;
import io.blocktics.monitoring.web.MonitoringCharts.DonutDto;
import io.blocktics.monitoring.web.MonitoringCharts.GaugeDto;
import io.blocktics.monitoring.web.MonitoringCharts.SliceDto;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class MonitoringChartsTest {

    private static AppActivityDto app(String name, long requests, long average) {
        return new AppActivityDto(name, new ActivityDto(requests, average, average, 0, null, null), false);
    }

    private static MonitoringCharts charts(int cpu, int memory, int disk, AppActivityDto... apps) {
        ResourcesDto resources = new ResourcesDto(Duration.ofHours(1), 8, cpu, null, new UsageDto(1, 100), null,
            new UsageDto(memory, 100), true, new UsageDto(disk, 100), 77L * 1024 * 1024, null);
        return new MonitoringCharts(new OverviewDto(Level.OK, List.of(), resources, new ThreadsDto(10, 10, 3, 7, 0, 0, List.of()),
            List.of(), List.of(apps), List.of(), List.of()), new MonitoringFormat());
    }

    @Test
    void gaugesSayInWordsWhenTheyAreHigh() {
        assertThat(charts(74, 75, 90).summary()).extracting(GaugeDto::warning).containsExactly(null, "Alto", "Casi al límite");
        // Sin base de datos conocida no se inventa su velocímetro
        assertThat(charts(0, 0, 0).gauges()).hasSize(4);
    }

    /** El disco es de todo el servidor: se dice, y aparte lo que ocupa BlockTics. */
    @Test
    void tellsTheServerFromTheContainer() {
        assertThat(charts(0, 0, 0).summary()).extracting(GaugeDto::title)
            .containsExactly("CPU de BlockTics", "Memoria del contenedor", "Disco del servidor");
        assertThat(charts(0, 0, 0).summary().getLast().detail()).endsWith("los datos de BlockTics ocupan 77 MB");
    }

    @Test
    void donutPartsAddUpAndFollowEachOther() {
        DonutDto donut = charts(0, 0, 0, app("Tienda", 30, 5), app("CMS", 10, 5), app("Sin uso", 0, 0)).requestsByApp();
        assertThat(donut.total()).isEqualTo(40);
        assertThat(donut.slices()).extracting(SliceDto::name).containsExactly("CMS", "Tienda");
        assertThat(donut.slices().get(1).start()).isEqualTo(25, within(0.01));
        assertThat(donut.slices().get(1).percent()).isEqualTo(75, within(0.01));
    }

    @Test
    void leastUsedAppsAreGrouped() {
        AppActivityDto[] apps = IntStream.rangeClosed(1, 8).mapToObj(i -> app("App " + i, i, 1)).toArray(AppActivityDto[]::new);
        assertThat(charts(0, 0, 0, apps).requestsByApp().slices()).hasSize(MonitoringCharts.MAX_APPS + 1)
            .last().satisfies(s -> {
                assertThat(s.name()).isEqualTo("Otras");
                assertThat(s.value()).isEqualTo(1 + 2 + 3);
            });
    }

    @Test
    void emptyChartsAndBarsAreSafe() {
        assertThat(charts(0, 0, 0).requestsByApp()).isEqualTo(new DonutDto(0, List.of()));
        assertThat(charts(0, 0, 0).responseTimes()).isEmpty();
        assertThat(charts(0, 0, 0, app("CMS", 1, 0)).responseTimes()).containsExactly(new BarDto("CMS", 0, 0));
        assertThat(charts(0, 0, 0, app("CMS", 1, 50), app("Tienda", 1, 200)).responseTimes())
            .containsExactly(new BarDto("Tienda", 200, 100), new BarDto("CMS", 50, 25));
    }
}
