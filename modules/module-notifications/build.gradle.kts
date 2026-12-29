tasks.jar {
    manifest {
        attributes(
            "BlockTics-Plugin-Class" to "io.blocktics.notifications.NotificationsApp",
            "BlockTics-Plugin-Id" to "notifications",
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
    implementation(libs.spring.boot.starter.validation)
    implementation(libs.flyway.core)
    implementation(libs.flyway.database.postgresql)

    testImplementation(libs.spring.boot.starter.test)
}
