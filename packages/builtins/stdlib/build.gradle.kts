plugins { id("library") }

dependencies {
    api(project(":core"))

    testImplementation(project(":builtins-yaml"))
    testImplementation(project(":builtins-re2"))
    testImplementation(libs.snakeyaml.engine)
    testImplementation(libs.archunit)
}
