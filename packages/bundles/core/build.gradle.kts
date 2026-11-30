plugins { id("library") }

dependencies {
    api(project(":core"))

    testImplementation(project(":stdlib"))
    testImplementation(project(":yaml"))
    testImplementation(libs.archunit)
}
