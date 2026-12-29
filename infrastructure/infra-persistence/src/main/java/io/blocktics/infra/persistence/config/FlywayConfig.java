package io.blocktics.infra.persistence.config;

import org.flywaydb.core.Flyway;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configuración de Flyway para la plataforma.
 *
 * Cada app gestiona sus propias migraciones con una tabla separada.
 * Esta config maneja solo las migraciones del schema base de la plataforma.
 */
@Configuration
public class FlywayConfig {

    /**
     * Tabla de historial separada para el schema de la plataforma.
     * Las apps usan su propia tabla: <appname>_flyway_schema_history
     */
    @Bean
    public FlywayMigrationStrategy flywayMigrationStrategy() {
        return flyway -> {
            Flyway configured = Flyway.configure()
                    .configuration(flyway.getConfiguration())
                    .table("blocktics_schema_history")
                    .locations("classpath:db/migration")
                    .baselineOnMigrate(true)
                    .outOfOrder(true)
                    .load();
            configured.repair();
            configured.migrate();
        };
    }
}
