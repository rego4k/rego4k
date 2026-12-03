plugins { id("library") }

dependencies {
    api(project(":core"))

    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(project(":builtins-stdlib-provided"))
    testImplementation(project(":builtins-stdlib-impure"))
    testImplementation(project(":builtins-yaml"))
    testImplementation(libs.archunit)
}
