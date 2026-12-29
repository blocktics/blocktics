tasks.jar {
    manifest {
        attributes(
            "BlockTics-Plugin-Class" to "io.blocktics.apps.workflows.WorkflowsApp",
            "BlockTics-Plugin-Id" to "workflows",
            "BlockTics-Plugin-Version" to project.version
        )
    }
}

dependencies {
    implementation(libs.blocktics.sdk)

    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.thymeleaf)
    implementation(libs.spring.boot.starter.security)
    implementation(libs.spring.boot.starter.data.jpa)
    implementation(libs.jackson.databind)

    testImplementation(libs.spring.boot.starter.test)
}
