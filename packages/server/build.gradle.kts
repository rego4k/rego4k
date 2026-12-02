plugins { id("server") }

dependencies {
    api(project(":decisions-signing"))
    api(libs.http4k.core)
    implementation(libs.http4k.api.openapi)
    implementation(libs.http4k.format.kondor.json)
    implementation(project(":builtins-stdlib-pure"))
    implementation(project(":builtins-stdlib-provided"))
    implementation(project(":builtins-stdlib-impure"))
    implementation(project(":builtins-yaml"))

    testImplementation(libs.archunit)
}
