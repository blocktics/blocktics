package io.blocktics.registry.web;

import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.TenantContext;
import io.blocktics.platform.app.AppDescriptor;
import io.blocktics.platform.app.PlatformApp;
import io.blocktics.platform.app.SlotContribution;
import io.blocktics.platform.app.SlotType;
import io.blocktics.registry.AppRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SlotContributionAdviceTest {

    @Mock
    private AppRegistry appRegistry;

    @Mock
    private PlatformAPI platformAPI;

    private SlotContributionAdvice advice;

    @BeforeEach
    void setUp() {
        advice = new SlotContributionAdvice(appRegistry, platformAPI);
    }

    @Test
    void slotMap_shouldGroupAndSupportClientExtensions() {
        UUID instanceId = UUID.randomUUID();
        when(platformAPI.currentTenant()).thenReturn(new TenantContext(instanceId, "test.local", null));

        PlatformApp app = new PlatformApp() {
            @Override
            public AppDescriptor descriptor() {
                return AppDescriptor.of("test-app", "1.0.0", "Test App");
            }

            @Override
            public List<io.blocktics.platform.app.RouteDefinition> routes() {
                return List.of();
            }

            @Override
            public List<io.blocktics.platform.app.Permission> permissions() {
                return List.of();
            }

            @Override
            public void onInstall(io.blocktics.platform.app.AppContext ctx) {}

            @Override
            public void onEnable() {}

            @Override
            public void onDisable() {}

            @Override
            public List<io.blocktics.platform.app.NavContribution> navigation() {
                return List.of();
            }

            @Override
            public List<SlotContribution> widgets() {
                return List.of(
                        SlotContribution.of("dashboard.widgets", "/admin/test/stats", 10),
                        SlotContribution.clientExtension("dashboard.widgets", "bt-react-widget",
                                List.of("/static/react/widget.js"), List.of("/static/react/widget.css"), 20, null)
                );
            }
        };

        when(appRegistry.getInstalledApps()).thenReturn(List.of(app));
        when(appRegistry.getWidgetsForSlot(eq("dashboard.widgets"), any())).thenReturn(app.widgets());

        Authentication auth = new UsernamePasswordAuthenticationToken("user", "pass",
                List.of(new SimpleGrantedAuthority("ROLE_USER")));

        Map<String, List<SlotContribution>> slotMap = advice.slotMap(auth);

        assertThat(slotMap).containsKey("dashboard.widgets");
        List<SlotContribution> widgets = slotMap.get("dashboard.widgets");
        assertThat(widgets).hasSize(2);

        SlotContribution htmxWidget = widgets.get(0);
        assertThat(htmxWidget.type()).isEqualTo(SlotType.HTMX_FRAGMENT);
        assertThat(htmxWidget.isClientExtension()).isFalse();
        assertThat(htmxWidget.fragmentEndpoint()).isEqualTo("/admin/test/stats");

        SlotContribution clientExtWidget = widgets.get(1);
        assertThat(clientExtWidget.type()).isEqualTo(SlotType.CLIENT_EXTENSION);
        assertThat(clientExtWidget.isClientExtension()).isTrue();
        assertThat(clientExtWidget.customElementTag()).isEqualTo("bt-react-widget");
        assertThat(clientExtWidget.scriptUrls()).containsExactly("/static/react/widget.js");
        assertThat(clientExtWidget.styleUrls()).containsExactly("/static/react/widget.css");
    }
}
