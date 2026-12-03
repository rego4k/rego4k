plugins { id("library") }

dependencies {
    api(project(":core"))

    testImplementation(libs.snakeyaml.engine)
    testImplementation(libs.archunit)
}
