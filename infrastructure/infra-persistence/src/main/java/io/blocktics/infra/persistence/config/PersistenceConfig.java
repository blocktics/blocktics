package io.blocktics.infra.persistence.config;

import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * Configuración JPA compartida para toda la plataforma.
 *
 * EntityScan y EnableJpaRepositories apuntan al package raíz io.blocktics
 * para que Spring encuentre entidades y repositorios de módulos y apps.
 */
@Configuration
@EnableTransactionManagement
@EnableJpaAuditing
@EntityScan(basePackages = "io.blocktics")
@EnableJpaRepositories(basePackages = "io.blocktics")
public class PersistenceConfig {
    // La configuración de datasource viene de application.yml vía Spring Boot autoconfigure
}
