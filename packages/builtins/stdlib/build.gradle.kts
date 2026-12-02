plugins { id("library") }

dependencies {
    api(project(":core"))

    testImplementation(project(":builtins-yaml"))
    testImplementation(project(":builtins-impure"))
    testImplementation(project(":builtins-re2"))
    testImplementation(project(":bundles-core"))
    testImplementation(libs.snakeyaml.engine)
    testImplementation(libs.archunit)
}
