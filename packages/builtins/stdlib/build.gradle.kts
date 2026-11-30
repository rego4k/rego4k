plugins { id("library") }

dependencies {
    api(project(":core"))

    testImplementation(project(":builtins-yaml"))
    testImplementation(libs.snakeyaml.engine)
    testImplementation(libs.archunit)
}
