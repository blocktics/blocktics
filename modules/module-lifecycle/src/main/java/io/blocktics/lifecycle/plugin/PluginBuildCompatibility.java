package io.blocktics.lifecycle.plugin;

import java.io.IOException;
import java.nio.file.Path;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

/**
 * Rechaza los JAR de plugins compilados contra una generación de Spring Boot distinta de la del core.
 *
 * <p>Desde la migración a Spring Boot 4 (docs/development/SPRING_BOOT_4_MIGRATION.md, Fase 4) el core usa
 * Jackson 3, Spring Framework 7 e Hibernate 7. Un plugin compilado contra Spring Boot 3.5 importa clases que ya
 * no existen ({@code com.fasterxml.jackson.databind.*}, paquetes movidos de Boot) y fallaría tarde, a mitad de la
 * carga o en la primera petición. Por eso el {@code workspace-template} escribe en el {@code MANIFEST.MF} la
 * versión de Spring Boot con la que se compiló, y el core la exige antes de cargar nada.</p>
 */
public final class PluginBuildCompatibility {

    /** Atributo del {@code MANIFEST.MF} que el workspace-template escribe al construir el JAR. */
    public static final String SPRING_BOOT_VERSION_ATTRIBUTE = "Spring-Boot-Version";

    /** Generación (versión mayor) de Spring Boot del core. */
    public static final int REQUIRED_SPRING_BOOT_MAJOR = 4;

    private PluginBuildCompatibility() {
    }

    /**
     * Verifica que el JAR declare una versión de Spring Boot de la misma generación que el core.
     *
     * @throws IllegalStateException con un mensaje accionable si falta el atributo o la generación no coincide
     */
    public static void requireCompatibleBuild(Path jarPath) {
        String jarName = jarPath.getFileName().toString();
        String declared = readSpringBootVersion(jarPath);
        if (declared == null || declared.isBlank()) {
            throw new IllegalStateException(
                "El JAR '" + jarName + "' no declara " + SPRING_BOOT_VERSION_ATTRIBUTE + " en MANIFEST.MF: "
                + "probablemente se compiló contra Spring Boot 3.5. Recompílalo con el workspace-template de "
                + "Spring Boot " + REQUIRED_SPRING_BOOT_MAJOR + ".x y blocktics-sdk 2.x.");
        }
        int major = majorOf(declared);
        if (major != REQUIRED_SPRING_BOOT_MAJOR) {
            throw new IllegalStateException(
                "El JAR '" + jarName + "' se compiló contra Spring Boot " + declared.trim()
                + " y este core usa Spring Boot " + REQUIRED_SPRING_BOOT_MAJOR + ".x. Recompílalo con el "
                + "workspace-template y blocktics-sdk de la misma generación.");
        }
    }

    private static String readSpringBootVersion(Path jarPath) {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            Manifest manifest = jar.getManifest();
            if (manifest == null) {
                return null;
            }
            Attributes attributes = manifest.getMainAttributes();
            return attributes.getValue(SPRING_BOOT_VERSION_ATTRIBUTE);
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo leer MANIFEST.MF de '" + jarPath.getFileName() + "'", e);
        }
    }

    private static int majorOf(String version) {
        String trimmed = version.trim();
        int end = 0;
        while (end < trimmed.length() && Character.isDigit(trimmed.charAt(end))) {
            end++;
        }
        if (end == 0) {
            return -1;
        }
        try {
            return Integer.parseInt(trimmed.substring(0, end));
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
