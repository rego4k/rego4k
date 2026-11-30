plugins { id("library") }

dependencies {
    api(project(":bundles-core"))

    testImplementation(project(":builtins-stdlib"))
    testImplementation(project(":builtins-yaml"))
    testImplementation(libs.archunit)
}
