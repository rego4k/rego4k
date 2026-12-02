plugins { id("library") }

dependencies {
    api(project(":builtins-stdlib"))

    testImplementation(libs.archunit)
}
