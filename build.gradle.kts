import groovy.json.JsonOutput
import io.spring.gradle.dependencymanagement.dsl.DependencyManagementExtension
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent

plugins {
    alias(libs.plugins.spring.boot) apply false
    alias(libs.plugins.spring.dependency.management) apply false
}

val javaTargetVersion = libs.versions.java.get().toInt()
val springBootVersion = libs.versions.springBoot.get()

allprojects {
    group = "io.blocktics"
    // 2.x = generación Spring Boot 4 / Jackson 3 (los plugins 1.x, de Spring Boot 3.5, no son compatibles)
    // Al publicar, el CI la fija con -PreleaseVersion=X.Y.Z
    version = providers.gradleProperty("releaseVersion").getOrElse("2.0.0-SNAPSHOT")

    repositories {
        mavenCentral()
        mavenLocal()
    }
}

subprojects {
    // Aplicar configuración Java solo a los submódulos hoja (evita JARs vacíos en apps/, modules/, etc.)
    if (childProjects.isNotEmpty()) return@subprojects

    apply(plugin = "java-library")
    apply(plugin = "io.spring.dependency-management")

    extensions.configure<JavaPluginExtension> {
        sourceCompatibility = JavaVersion.toVersion(javaTargetVersion)
        targetCompatibility = JavaVersion.toVersion(javaTargetVersion)
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(javaTargetVersion))
        }
    }

    tasks.withType<JavaCompile>().configureEach {
        options.release.set(javaTargetVersion)
        options.encoding = "UTF-8"
        options.compilerArgs.add("-parameters")
    }

    extensions.configure<DependencyManagementExtension> {
        imports {
            mavenBom("org.springframework.boot:spring-boot-dependencies:$springBootVersion")
        }
    }

    configurations.configureEach {
        // Evitar conflicto con Logback de Spring Boot (binding slf4j-reload4j transitivo)
        exclude(group = "org.slf4j", module = "slf4j-reload4j")
    }

    dependencies {
        // Gradle 9 ya no aporta el lanzador de JUnit Platform: cada módulo con tests lo necesita
        "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
    }

    // Cada JAR lleva su licencia
    val licenseFiles = rootProject.files("LICENSE", "COPYING", "NOTICE")

    // Marca de generación que exige el core al cargar un JAR como plugin (PluginBuildCompatibility)
    tasks.named<Jar>("jar") {
        metaInf { from(licenseFiles) }
        manifest {
            attributes("Spring-Boot-Version" to springBootVersion)
        }
    }

    // Cada módulo resuelve lo suyo: Gradle no permite resolver la configuración de otro proyecto
    tasks.register("runtimeDependencyList") {
        val root = configurations.named("runtimeClasspath").flatMap { it.incoming.resolutionResult.rootComponent }
        val output = layout.buildDirectory.file("runtime-dependencies.txt")
        inputs.files(configurations.named("runtimeClasspath"))
        outputs.file(output)
        doLast {
            val seen = linkedSetOf<ResolvedComponentResult>()
            val pending = ArrayDeque(listOf(root.get()))
            while (pending.isNotEmpty()) {
                val component = pending.removeFirst()
                if (!seen.add(component)) continue
                component.dependencies.filterIsInstance<ResolvedDependencyResult>().forEach { pending.add(it.selected) }
            }
            output.get().asFile.writeText(seen.mapNotNull { it.id as? ModuleComponentIdentifier }
                .map { "${it.group}:${it.module}:${it.version}" }.sorted().joinToString("\n"))
        }
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        testLogging {
            events(TestLogEvent.FAILED, TestLogEvent.SKIPPED)
            exceptionFormat = TestExceptionFormat.SHORT
            showStandardStreams = false
        }
    }
}

// Dependencias de ejecución de todos los módulos y apps, en el formato propio de osv-scanner.
// El CI lo analiza con las excepciones de osv-scanner.toml.
tasks.register("dependencyInventory") {
    group = "verification"
    description = "Escribe build/osv-inventory.json para analizarlo con osv-scanner"
    val lists = files(subprojects.filter { it.childProjects.isEmpty() }
        .map { module -> module.layout.buildDirectory.file("runtime-dependencies.txt") })
    val output = layout.buildDirectory.file("osv-inventory.json")
    dependsOn(subprojects.filter { it.childProjects.isEmpty() }.map { "${it.path}:runtimeDependencyList" })
    inputs.files(lists)
    outputs.file(output)
    doLast {
        val packages = lists.files.flatMap { it.readLines() }.filter { it.isNotBlank() }.distinct().sorted().map {
            val (group, module, version) = it.split(":")
            mapOf("package" to mapOf("name" to "$group:$module", "version" to version, "ecosystem" to "Maven"))
        }
        check(packages.isNotEmpty()) { "Inventario de dependencias vacío" }
        output.get().asFile.writeText(JsonOutput.toJson(mapOf("results" to listOf(mapOf("packages" to packages)))))
        logger.lifecycle("${packages.size} dependencias en ${output.get().asFile}")
    }
}
