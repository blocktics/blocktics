dependencies {
    implementation(libs.blocktics.sdk)
    implementation(project(":infrastructure:infra-persistence"))
    implementation(project(":modules:module-auth"))
    implementation(project(":modules:module-app-registry"))
    implementation(project(":modules:module-lifecycle"))

    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.thymeleaf)
    implementation(libs.thymeleaf.layout.dialect)
    implementation(libs.spring.boot.starter.security)
    implementation(libs.spring.boot.starter.validation)
    implementation(libs.jackson.databind)

    testImplementation(libs.spring.boot.starter.test)
}
