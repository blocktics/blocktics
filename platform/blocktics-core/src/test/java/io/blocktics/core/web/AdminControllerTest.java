package io.blocktics.core.web;

import io.blocktics.auth.repository.InstanceRepository;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.monitoring.service.ServiceHealthReader;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.TenantContext;
import io.blocktics.registry.AppRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.actuate.endpoint.CompositeHealthDescriptor;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.health.actuate.endpoint.IndicatedHealthDescriptor;
import org.springframework.boot.health.contributor.Status;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.ui.ExtendedModelMap;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminControllerTest {

    private final InstanceRepository instances = mock(InstanceRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final AppRegistry registry = mock(AppRegistry.class);
    private final PlatformAPI platform = mock(PlatformAPI.class);
    private final HealthEndpoint healthEndpoint = mock(HealthEndpoint.class);
    private final AdminController controller = new AdminController(instances, users, registry, platform,
        new ServiceHealthReader(healthEndpoint));
    private final UUID instanceId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(platform.currentTenant()).thenReturn(new TenantContext(instanceId, "localhost", null));
        when(registry.getInstalledApps()).thenReturn(List.of());
        when(users.countByInstanceId(instanceId)).thenReturn(4L);
        when(users.count()).thenReturn(90L);
        when(instances.count()).thenReturn(7L);
    }

    private ExtendedModelMap dashboardAs(String... authorities) {
        ExtendedModelMap model = new ExtendedModelMap();
        controller.dashboard(new TestingAuthenticationToken("ana", null, authorities), model);
        return model;
    }

    @Test
    void superAdminSeesPlatformTotals() {
        assertThat(dashboardAs("ROLE_SUPER_ADMIN"))
            .containsEntry("totalInstances", 7L).containsEntry("totalUsers", 90L).containsEntry("instanceUsers", 4L)
            .containsEntry("showMonitoring", true);
    }

    @Test
    void adminOnlySeesTheirInstance() {
        assertThat(dashboardAs("ROLE_ADMIN")).containsEntry("instanceUsers", 4L)
            .containsEntry("showMonitoring", false)
            .doesNotContainKeys("totalInstances", "totalUsers", "activeInstances");
        verify(users, never()).count();
    }

    @Test
    void editorAndPermissionOnlyUsersSeeNoCounters() {
        assertThat(dashboardAs("ROLE_EDITOR")).containsEntry("showAdminStats", false)
            .doesNotContainKeys("instanceUsers", "totalUsers", "totalInstances");
        assertThat(dashboardAs("objects:pedido:read")).containsEntry("limitedPanel", true)
            .doesNotContainKeys("instanceUsers", "apps");
    }

    @Test
    void healthReportsAFailure() {
        IndicatedHealthDescriptor down = mock(IndicatedHealthDescriptor.class);
        when(down.getStatus()).thenReturn(Status.DOWN);
        IndicatedHealthDescriptor up = mock(IndicatedHealthDescriptor.class);
        when(up.getStatus()).thenReturn(Status.UP);
        CompositeHealthDescriptor all = mock(CompositeHealthDescriptor.class);
        when(all.getStatus()).thenReturn(Status.DOWN);
        when(all.getComponents()).thenReturn(Map.of("db", up, "mail", down));
        when(healthEndpoint.health()).thenReturn(all);
        ExtendedModelMap model = new ExtendedModelMap();
        controller.health(model);
        assertThat(model).containsEntry("healthy", false).containsEntry("failing", List.of("Correo"));
    }
}
