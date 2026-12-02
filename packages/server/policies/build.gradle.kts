plugins { id("library") }

dependencies {
    api(project(":server-core"))
    implementation(libs.http4k.format.kondor.json)

    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(project(":builtins-stdlib-provided"))
    testImplementation(project(":builtins-stdlib-impure"))
    testImplementation(project(":builtins-yaml"))
    testImplementation(libs.http4k.client.okhttp)
    testImplementation(libs.archunit)
    testImplementation(libs.okeydoke)
}
