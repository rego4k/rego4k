plugins { id("library") }

dependencies {
    api(project(":builtins-stdlib-pure"))

    testImplementation(libs.archunit)
}
