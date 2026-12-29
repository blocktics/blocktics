package io.blocktics.lifecycle.plugin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PluginBuildCompatibilityTest {

    @TempDir
    Path dir;

    @Test
    void acceptsJarsBuiltWithSpringBoot4() throws IOException {
        assertThatCode(() -> PluginBuildCompatibility.requireCompatibleBuild(jar("4.2.1"))).doesNotThrowAnyException();
        assertThatCode(() -> PluginBuildCompatibility.requireCompatibleBuild(jar("4.0.11"))).doesNotThrowAnyException();
    }

    @Test
    void rejectsJarsBuiltWithSpringBoot3() throws IOException {
        Path jar = jar("3.5.16");
        assertThatThrownBy(() -> PluginBuildCompatibility.requireCompatibleBuild(jar))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("Spring Boot 3.5.16")
            .hasMessageContaining("4.x");
    }

    @Test
    void rejectsJarsWithoutTheBuildMarker() throws IOException {
        Path jar = jar(null);
        assertThatThrownBy(() -> PluginBuildCompatibility.requireCompatibleBuild(jar))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("no declara Spring-Boot-Version");
    }

    @Test
    void rejectsUnparseableVersions() throws IOException {
        Path jar = jar("latest");
        assertThatThrownBy(() -> PluginBuildCompatibility.requireCompatibleBuild(jar))
            .isInstanceOf(IllegalStateException.class);
    }

    private Path jar(String springBootVersion) throws IOException {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        if (springBootVersion != null) {
            manifest.getMainAttributes().putValue(PluginBuildCompatibility.SPRING_BOOT_VERSION_ATTRIBUTE, springBootVersion);
        }
        Path target = dir.resolve("plugin-" + springBootVersion + ".jar");
        try (JarOutputStream ignored = new JarOutputStream(Files.newOutputStream(target), manifest)) {
            // solo el MANIFEST
        }
        return target;
    }
}
