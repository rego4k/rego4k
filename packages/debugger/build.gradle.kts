plugins { id("debugger") }

dependencies {
    api(project(":core"))
    api(libs.http4k.core)
    implementation(project(":builtins-stdlib-pure"))
    implementation(project(":builtins-stdlib-provided"))
    implementation(project(":builtins-stdlib-impure"))
    implementation(project(":builtins-yaml"))

    testImplementation(libs.archunit)
}
