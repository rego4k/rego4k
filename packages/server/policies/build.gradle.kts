plugins { id("library") }

dependencies {
    api(project(":server-core"))
    implementation(libs.http4k.format.kondor.json)

    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(project(":builtins-stdlib-provided"))
    testImplementation(project(":builtins-stdlib-impure"))
    testImplementation(libs.archunit)
}
