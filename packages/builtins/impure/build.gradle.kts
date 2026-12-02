plugins { id("library") }

dependencies {
    api(project(":builtins-stdlib"))

    testImplementation(project(":builtins-yaml"))
    testImplementation(project(":builtins-re2"))
    testImplementation(project(":bundles-core"))
    testImplementation(libs.snakeyaml.engine)
    testImplementation(libs.archunit)
}
