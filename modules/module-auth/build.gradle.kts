dependencies {
    api(libs.blocktics.sdk)
    api(project(":infrastructure:infra-persistence"))
    api(libs.spring.boot.starter.security)

    implementation(libs.spring.security.webauthn)
    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.data.redis)
    implementation(libs.jackson.databind)
    implementation(libs.spring.boot.starter.validation)
    implementation(libs.jjwt.api)
    runtimeOnly(libs.jjwt.impl)
    runtimeOnly(libs.jjwt.jackson)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.spring.security.test)
    testImplementation(libs.testcontainers.junit.jupiter)
    testImplementation(libs.testcontainers.core)
}
