package smoketest.plugin;

import io.blocktics.platform.widget.PageWidgetDefinition;
import io.blocktics.platform.widget.PageWidgetProvider;
import io.blocktics.smoketest.api.SmokeGreetingService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Map;

/**
 * Módulo PF4J {@code widget-web} de prueba: inyecta el {@link SmokeGreetingService} que exporta
 * {@link SmokeGreetingServicePlugin} y registra un componente en el catálogo del Page Builder.
 * La descripción del widget usa el servicio, así el test comprueba que la inyección funcionó.
 */
public final class SmokeGreetingWidgetPlugin {

    public static final String ID = "smoke-greeting-web";
    public static final String WIDGET_CODE = "smoke-greeting";

    private SmokeGreetingWidgetPlugin() {
    }

    @Configuration
    public static class Config {
        @Bean
        public PageWidgetProvider smokeGreetingWidget(SmokeGreetingService greetingService) {
            String description = greetingService.greet("Page Builder");
            return () -> List.of(new PageWidgetDefinition(
                WIDGET_CODE, "Smoke Greeting", "test", description, "hand",
                List.of("main"), Map.of(), List.of(), List.of(), "<p>{{greeting}}</p>"));
        }
    }
}
