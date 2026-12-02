plugins { id("library") }

dependencies {
    api(project(":signing"))

    testImplementation(project(":decisions-signing"))
    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(libs.archunit)
}
