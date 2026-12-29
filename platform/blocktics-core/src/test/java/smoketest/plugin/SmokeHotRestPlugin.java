package smoketest.plugin;

import io.blocktics.platform.app.AppContext;
import io.blocktics.platform.app.AppDescriptor;
import io.blocktics.platform.app.Permission;
import io.blocktics.platform.app.PlatformApp;
import io.blocktics.platform.app.RouteDefinition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Módulo PF4J mínimo para {@code PlatformSmokeIntegrationTest}.
 *
 * <p>Vive fuera de {@code io.blocktics} a propósito: el core escanea {@code io.blocktics.*}, y estas
 * clases solo deben existir dentro del sub-contexto hijo que crea {@code Pf4jPluginRuntime}.</p>
 */
public final class SmokeHotRestPlugin {

    public static final String ID = "smoke-hot-rest";
    public static final String PUBLIC_PREFIX = "/api/v1/smoke-hot/public";

    private SmokeHotRestPlugin() {
    }

    @Configuration
    public static class Config {
        @Bean
        public PlatformApp smokeHotApp() {
            return new PlatformApp() {
                @Override public AppDescriptor descriptor() {
                    return AppDescriptor.of(ID, "1.0.0", "Smoke Hot REST");
                }
                @Override public List<RouteDefinition> routes() {
                    return List.of(RouteDefinition.publicPrefix(PUBLIC_PREFIX));
                }
                @Override public List<Permission> permissions() { return List.of(); }
                @Override public void onInstall(AppContext ctx) { }
            };
        }

        @Bean
        public PingController smokePingController() {
            return new PingController();
        }
    }

    @RestController
    @RequestMapping("/api/v1/smoke-hot")
    public static class PingController {
        @GetMapping("/public/ping")
        public String publicPing() { return "pong"; }

        @GetMapping("/public/fail/{email}")
        public String publicFail(@PathVariable String email) { throw new IllegalStateException("sin saldo: " + email); }

        @GetMapping("/private/ping")
        public String privatePing() { return "secret"; }
    }
}
