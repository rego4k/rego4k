plugins { id("library") }

dependencies {
    api(project(":bundles-core"))

    testImplementation(project(":stdlib"))
    testImplementation(project(":yaml"))
    testImplementation(libs.archunit)
}
