import java.util.Properties
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.spring.boot)
}

dependencies {
    implementation(libs.blocktics.sdk)
    implementation(project(":infrastructure:infra-persistence"))
    implementation(project(":modules:module-auth"))
    implementation(project(":modules:module-users"))
    implementation(project(":modules:module-app-registry"))
    implementation(project(":modules:module-lifecycle"))
    implementation(project(":modules:module-permissions"))
    implementation(project(":modules:module-objects"))
    implementation(project(":modules:module-site-initializer"))
    implementation(project(":modules:module-backup"))
    implementation(project(":modules:module-monitoring"))
    implementation(project(":apps:app-cms"))
    implementation(project(":apps:app-workflows"))

    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.thymeleaf)
    implementation(libs.thymeleaf.layout.dialect)
    implementation(libs.spring.boot.starter.security)
    implementation(libs.thymeleaf.extras.springsecurity6)
    implementation(libs.spring.boot.starter.data.redis)
    implementation(libs.spring.boot.starter.actuator)
    implementation(libs.pf4j)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.spring.boot.starter.webmvc.test)
    testImplementation(libs.spring.security.test)
    testImplementation(libs.testcontainers.junit.jupiter)
    testImplementation(libs.testcontainers.postgresql)
}

// Licencias de las librerías incluidas en el JAR (ver licenses/README.md)
val thirdPartyLicenses = tasks.register("thirdPartyLicenses") {
    group = "build"
    description = "Escribe build/licenses/THIRD-PARTY.txt con las licencias de las librerías incluidas"
    val artifacts = configurations.named("runtimeClasspath").flatMap { it.incoming.artifacts.resolvedArtifacts }
    val texts = layout.projectDirectory.dir("licenses")
    val apache = texts.file("apache-2.0.txt")
    val output = layout.buildDirectory.file("licenses/THIRD-PARTY.txt")
    inputs.files(configurations.named("runtimeClasspath"))
    inputs.dir(texts)
    inputs.file(apache)
    outputs.file(output)
    doLast {
        val assigned = Properties().apply { texts.file("licenses.properties").asFile.inputStream().use { load(it) } }
        val licenseName = Regex("(LICEN[CS]E|COPYING)([-._].*)?", RegexOption.IGNORE_CASE)
        val noticeName = Regex("NOTICE([-._].*)?", RegexOption.IGNORE_CASE)
        fun clean(text: String) = text.replace("\r\n", "\n").trimEnd().trimStart('\n', '\uFEFF')

        // Texto → librerías que lo usan: los que se repiten se escriben una sola vez
        val users = linkedMapOf<String, MutableList<String>>()
        val missing = mutableListOf<String>()
        artifacts.get().mapNotNull { artifact ->
            (artifact.id.componentIdentifier as? ModuleComponentIdentifier)?.let { it to artifact.file }
        }.sortedBy { it.first.displayName }.forEach { (id, file) ->
            ZipFile(file).use { zip ->
                val entries = zip.entries().asSequence().filter { !it.isDirectory && !it.name.endsWith(".class") }.toList()
                fun read(name: Regex) = entries.filter { name.matches(it.name.substringAfterLast('/')) }
                    .map { clean(zip.getInputStream(it).reader().readText()) }.filter { it.isNotBlank() }
                val licenses = read(licenseName).ifEmpty {
                    when (val name = assigned.getProperty("${id.group}/${id.module}") ?: assigned.getProperty(id.group)) {
                        null -> emptyList<String>().also { missing += id.displayName }
                        "apache-2.0" -> listOf(clean(apache.asFile.readText()))
                        else -> listOf(clean(texts.file(name).asFile.readText()))
                    }
                }
                (licenses + read(noticeName)).distinct().forEach { users.getOrPut(it) { mutableListOf() } += id.displayName }
            }
        }
        check(missing.isEmpty()) {
            "Sin texto de licencia: $missing. Revisa su licencia y asígnala en ${texts.file("licenses.properties").asFile}"
        }
        users.getOrPut(clean(apache.asFile.readText())) { mutableListOf() } += "Spring Boot Loader y spring-boot-jarmode-tools (los añade bootJar)"
        users.getOrPut(clean(texts.file("heroicons.txt").asFile.readText())) { mutableListOf() } += "Heroicons (iconos de las plantillas)"

        val line = "=".repeat(80)
        output.get().asFile.writeText(buildString {
            append("BlockTics incluye los siguientes componentes de terceros. Cada uno conserva su propia licencia.\n")
            users.forEach { (text, components) ->
                append("\n$line\n${components.joinToString("\n")}\n$line\n\n$text\n")
            }
        })
        logger.lifecycle("${users.values.flatten().distinct().size} componentes en ${output.get().asFile}")
    }
}

tasks.bootJar {
    archiveFileName.set("blocktics-core.jar")
    metaInf { from(thirdPartyLicenses) }
    manifest {
        // Permite cargar JARs externos de cada workspace vía LOADER_PATH=/app/extensions
        attributes("Main-Class" to "org.springframework.boot.loader.launch.PropertiesLauncher")
    }
}

tasks.jar {
    enabled = false
}
