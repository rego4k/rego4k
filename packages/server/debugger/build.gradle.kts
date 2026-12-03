plugins { id("debugger") }

dependencies {
    api(project(":core"))
    api(project(":server-core"))
    api(libs.http4k.core)
    api(libs.kotlinx.html)
    implementation(libs.http4k.web.datastar)
    implementation(libs.http4k.api.openapi)
    implementation(libs.http4k.format.kondor.json)
    implementation(project(":builtins-stdlib-pure"))
    implementation(project(":builtins-stdlib-provided"))
    implementation(project(":builtins-stdlib-impure"))
    implementation(project(":builtins-yaml"))

    testImplementation(project(":builtins-http4k-http-send"))
    testImplementation(project(":server-policies"))
    testImplementation(libs.http4k.testing.webdriver.datastar)
    testImplementation(libs.archunit)
    testImplementation(libs.okeydoke)
    testImplementation(libs.snakeyaml.engine)
    testImplementation(libs.graal.polyglot)
    testImplementation(libs.graal.js)
}
