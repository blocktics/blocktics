package io.blocktics.monitoring.service;

import io.blocktics.monitoring.service.ComponentResolver.MonitoredComponent;
import io.blocktics.monitoring.service.MonitoringService.Level;
import io.blocktics.monitoring.service.MonitoringService.OverviewDto;
import io.blocktics.monitoring.service.ResourceReader.BlockedThreadDto;
import io.blocktics.monitoring.service.ResourceReader.DatabasePoolDto;
import io.blocktics.monitoring.service.ResourceReader.ResourcesDto;
import io.blocktics.monitoring.service.ResourceReader.ThreadsDto;
import io.blocktics.monitoring.service.ResourceReader.UsageDto;
import io.blocktics.monitoring.service.ServiceHealthReader.ServiceDto;
import io.blocktics.monitoring.service.ServiceHealthReader.ServiceHealthDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MonitoringServiceTest {

    private static final MonitoredComponent SHOP = new MonitoredComponent("app:tienda", "Tienda");

    private final ServiceHealthReader health = mock(ServiceHealthReader.class);
    private final ResourceReader resources = mock(ResourceReader.class);
    private final ComponentResolver components = mock(ComponentResolver.class);
    private final ActivityMonitor activity = new ActivityMonitor();
    private final MonitoringService service = new MonitoringService(health, resources, activity, components);

    @BeforeEach
    void allFine() {
        services(true);
        resources(50, 0);
        threads(List.of());
        when(components.installedApps()).thenReturn(List.of(SHOP));
    }

    private void services(boolean mailUp) {
        when(health.read()).thenReturn(new ServiceHealthDto(mailUp, List.of(new ServiceDto("Correo", mailUp))));
    }

    private void resources(long diskPercent, int waitingForDatabase) {
        UsageDto half = new UsageDto(50, 100);
        when(resources.resources()).thenReturn(new ResourcesDto(Duration.ofHours(5), 8, 4, 20, half, null, half, true,
            new UsageDto(diskPercent, 100), null, new DatabasePoolDto(1, 1, 10, waitingForDatabase)));
    }

    private void threads(List<BlockedThreadDto> blocked) {
        when(resources.threads()).thenReturn(new ThreadsDto(10, 12, 3, 7, 1, 0, blocked));
    }

    @Test
    void everythingFine() {
        OverviewDto overview = service.overview();
        assertThat(overview.level()).isEqualTo(Level.OK);
        assertThat(overview.reasons()).isEmpty();
        // Las apps sin actividad también aparecen, junto al núcleo
        assertThat(overview.apps()).extracting(MonitoringService.AppActivityDto::name)
            .containsExactlyInAnyOrder("Tienda", "Núcleo de BlockTics");
    }

    @Test
    void recentErrorNeedsAttentionAndGoesFirst() {
        activity.recordError(SHOP, "IllegalStateException", "GET /x");
        OverviewDto overview = service.overview();
        assertThat(overview.level()).isEqualTo(Level.ATTENTION);
        assertThat(overview.reasons()).containsExactly("Errores en la última hora: Tienda");
        assertThat(overview.appsWithRecentErrors()).isEqualTo(1);
        assertThat(overview.apps().getFirst().name()).isEqualTo("Tienda");
    }

    @Test
    void fullDiskAndDatabaseQueueNeedAttention() {
        resources(90, 2);
        assertThat(service.overview().reasons()).containsExactly(
            "Hay peticiones esperando una conexión a la base de datos", "Queda poco espacio en el disco del servidor");
    }

    @Test
    void serviceDownAndDeadlockAreProblemsAndGoFirst() {
        resources(95, 0);
        services(false);
        threads(List.of(new BlockedThreadDto("a", "Object", "b", true)));
        OverviewDto overview = service.overview();
        assertThat(overview.level()).isEqualTo(Level.PROBLEM);
        assertThat(overview.reasons()).startsWith("No responde: Correo").hasSize(3);
        assertThat(overview.blockedThreads()).isEqualTo(1);
    }

    @Test
    void momentaryBlockedThreadIsNotAProblem() {
        threads(List.of(new BlockedThreadDto("a", "Object", "b", false)));
        assertThat(service.overview().level()).isEqualTo(Level.OK);
    }
}
