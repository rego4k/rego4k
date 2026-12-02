plugins { id("library") }

dependencies {
    api(project(":core"))

    testImplementation(project(":builtins-stdlib"))
    testImplementation(project(":builtins-impure"))
    testImplementation(project(":builtins-yaml"))
    testImplementation(libs.archunit)
}
