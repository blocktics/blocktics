dependencies {
    api(libs.blocktics.sdk)
    api(libs.spring.boot.starter.data.jpa)

    // Boot 4: la autoconfiguración de Flyway vive en su propio starter (spring-boot-flyway)
    implementation(libs.spring.boot.starter.flyway)
    implementation(libs.flyway.database.postgresql)
    runtimeOnly(libs.postgresql)

    testImplementation(libs.spring.boot.starter.test)
}
