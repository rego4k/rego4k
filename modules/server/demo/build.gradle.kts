// The demo of the decision server: an application with pre-loaded bundles and pages to try them. It is not published
// (see `gradle.properties`). `./gradlew :server-demo:run` starts it on http://localhost:8181. `-Pport=<port>` chooses
// another port.

plugins {
    id("library")
    application
}

application {
    applicationName = "rego4k-demo"
    mainClass.set("rego4k.demo.MainKt")
}

tasks.named<JavaExec>("run") {
    args(listOfNotNull(findProperty("port")?.toString()))
}

dependencies {
    implementation(project(":server-policies"))
    implementation(project(":server-signing"))
    implementation(project(":server-debugger"))
    implementation(project(":server-docs"))
    implementation(project(":builtins-stdlib-pure"))
    implementation(project(":builtins-stdlib-provided"))
    implementation(project(":builtins-stdlib-impure"))
    implementation(project(":builtins-yaml"))
    implementation(project(":builtins-http4k-send"))
    implementation(libs.http4k.web.datastar)
    implementation(libs.kotlinx.html)

    testImplementation(libs.http4k.testing.webdriver.datastar)
}
