plugins { id("debugger") }

dependencies {
    api(project(":core"))
    api(libs.http4k.core)
    implementation(project(":builtins-stdlib"))
    implementation(project(":builtins-impure"))
    implementation(project(":builtins-yaml"))

    testImplementation(libs.archunit)
}
