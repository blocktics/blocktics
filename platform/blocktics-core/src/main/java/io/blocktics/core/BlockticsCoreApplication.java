package io.blocktics.core;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.metrics.buffering.BufferingApplicationStartup;

/**
 * Único punto de entrada de la plataforma BlockTics.
 *
 * REGLA: Este es el ÚNICO @SpringBootApplication del proyecto.
 *        No crear otro en módulos ni apps.
 *
 * Los módulos son Spring @Configuration beans descubiertos vía component scan.
 * Las apps instalables implementan PlatformApp y son descubiertas vía AppRegistry.
 */
@SpringBootApplication(scanBasePackages = "io.blocktics")
public class BlockticsCoreApplication {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(BlockticsCoreApplication.class);
        app.setApplicationStartup(new BufferingApplicationStartup(2048));
        app.run(args);
    }
}
