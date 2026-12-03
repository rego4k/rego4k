plugins { id("library") }

dependencies {
    api(project(":bundles-core"))
    api(project(":signing-utils"))

    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(project(":builtins-yaml"))
    testImplementation(libs.archunit)
}
