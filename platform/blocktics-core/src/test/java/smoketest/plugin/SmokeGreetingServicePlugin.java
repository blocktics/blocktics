package smoketest.plugin;

import io.blocktics.smoketest.api.SmokeGreetingService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Módulo PF4J {@code service} de prueba: expone {@link SmokeGreetingService} para que un módulo
 * {@code widget-web} hermano lo inyecte desde el contexto compartido de plugins.
 */
public final class SmokeGreetingServicePlugin {

    public static final String ID = "smoke-greeting-service";

    private SmokeGreetingServicePlugin() {
    }

    @Configuration
    public static class Config {
        @Bean
        public SmokeGreetingService smokeGreetingService() {
            return new GreetingServiceImpl();
        }
    }

    public static class GreetingServiceImpl implements SmokeGreetingService {
        @Override
        public String greet(String name) {
            return "Hola, " + name;
        }
    }
}
