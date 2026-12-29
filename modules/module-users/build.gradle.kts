dependencies {
    implementation(libs.blocktics.sdk)
    implementation(project(":modules:module-auth"))

    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.thymeleaf)
    implementation(libs.thymeleaf.layout.dialect)
    implementation(libs.spring.boot.starter.security)
    implementation(libs.thymeleaf.extras.springsecurity6)
    implementation(libs.spring.boot.starter.validation)

    testImplementation(libs.spring.boot.starter.test)
}
