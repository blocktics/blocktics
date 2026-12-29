dependencies {
    implementation(libs.blocktics.sdk)
    implementation(project(":infrastructure:infra-persistence"))
    implementation(project(":modules:module-app-registry"))

    implementation(libs.spring.boot.starter.data.jpa)
    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.thymeleaf)
    implementation(libs.thymeleaf.layout.dialect)
    implementation(libs.spring.boot.starter.security)
    implementation(libs.thymeleaf.extras.springsecurity6)
    implementation(libs.pf4j)
    implementation(libs.jackson.databind)

    testImplementation(libs.spring.boot.starter.test)
}
