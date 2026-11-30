plugins { id("library") }

dependencies {
    api(project(":core"))

    testImplementation(project(":yaml"))
    testImplementation(libs.snakeyaml.engine)
    testImplementation(libs.archunit)
}
