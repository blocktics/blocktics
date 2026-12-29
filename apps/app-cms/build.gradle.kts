dependencies {
    implementation(libs.blocktics.sdk)

    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.thymeleaf)
    implementation(libs.thymeleaf.layout.dialect)
    implementation(libs.spring.boot.starter.data.jpa)
    implementation(libs.spring.boot.starter.validation)
    implementation(libs.spring.boot.starter.security)
    implementation(libs.jsoup)
    implementation(libs.jackson.databind)

    testImplementation(libs.spring.boot.starter.test)
}
