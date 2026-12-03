plugins { id("library") }

dependencies {
    api(project(":core"))

    testImplementation(libs.archunit)
}
