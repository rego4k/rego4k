plugins { id("library") }

dependencies {
    api(project(":bundles-core"))
    api(project(":testing-core"))

    testImplementation(project(":builtins-re2"))
    testImplementation(project(":builtins-stdlib-pure"))
}
