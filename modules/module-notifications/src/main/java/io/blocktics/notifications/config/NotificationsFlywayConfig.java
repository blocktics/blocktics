package io.blocktics.notifications.config;

import org.flywaydb.core.Flyway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.jpa.autoconfigure.EntityManagerFactoryDependsOnPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;

import javax.sql.DataSource;

/**
 * Ejecuta la migración Flyway autocontenida de {@code module-notifications}
 * ({@code bt_notif_schema_history}) después del Flyway del core y antes de Hibernate.
 *
 * <p>No expone un bean de tipo {@link Flyway} para no desactivar {@code FlywayAutoConfiguration} del core.</p>
 */
@Configuration
public class NotificationsFlywayConfig {

    private static final Logger log = LoggerFactory.getLogger(NotificationsFlywayConfig.class);

    @Bean(name = "notificationsSchemaMigrator")
    @DependsOn("flywayInitializer")
    public Object notificationsSchemaMigrator(DataSource dataSource) {
        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/plugin-migration/notifications")
                .table("bt_notif_schema_history")
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .load()
                .migrate();
        log.info("Esquema bt_notif_* verificado/migrado vía Flyway");
        return Boolean.TRUE;
    }

    @Bean
    public static EntityManagerFactoryDependsOnPostProcessor notificationsJpaDependsOnFlyway() {
        return new EntityManagerFactoryDependsOnPostProcessor("notificationsSchemaMigrator");
    }
}
