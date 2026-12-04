plugins { id("library") }

dependencies {
    api(project(":builtins-stdlib-pure"))

    testImplementation(project(":builtins-re2"))
    testImplementation(libs.archunit)
}
