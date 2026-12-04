plugins { id("library") }

dependencies {
    api(project(":builtins-stdlib-pure"))

    testImplementation(project(":builtins-stdlib"))
    testImplementation(project(":builtins-stdlib-provided"))
    testImplementation(project(":builtins-yaml"))
    testImplementation(project(":builtins-re2"))
    testImplementation(project(":bundles-core"))
    testImplementation(libs.snakeyaml.engine)
    testImplementation(libs.archunit)
    testImplementation(libs.jol.core)
}
