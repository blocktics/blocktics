package io.blocktics.core.config;

import jakarta.annotation.PostConstruct;
import nz.net.ultraq.thymeleaf.layoutdialect.LayoutDialect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.thymeleaf.spring6.SpringTemplateEngine;

/**
 * Registra LayoutDialect directamente en el SpringTemplateEngine después
 * de que todos los beans están creados.
 *
 * El enfoque @Bean en WebConfig puede fallar si SpringTemplateEngine se crea
 * antes de que ObjectProvider<IDialect> resuelva el bean. Este @PostConstruct
 * inyecta el engine directamente y garantiza que el dialecto siempre se registra.
 */
@Component
public class ThymeleafLayoutConfig {

    private static final Logger log = LoggerFactory.getLogger(ThymeleafLayoutConfig.class);

    private final SpringTemplateEngine templateEngine;

    public ThymeleafLayoutConfig(SpringTemplateEngine templateEngine) {
        this.templateEngine = templateEngine;
    }

    @PostConstruct
    public void registerLayoutDialect() {
        try {
            templateEngine.addDialect(new LayoutDialect());
            log.info("Thymeleaf LayoutDialect registrado correctamente en SpringTemplateEngine");
        } catch (Exception e) {
            // Ya registrado (por el @Bean en WebConfig u otro path) — no es un error
            log.debug("LayoutDialect ya estaba registrado: {}", e.getMessage());
        }
    }
}
