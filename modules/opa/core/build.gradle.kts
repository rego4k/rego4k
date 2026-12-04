plugins { id("library") }

dependencies {
    api(project(":bundles-core"))

    testImplementation(project(":builtins-re2"))
    testImplementation(project(":builtins-stdlib-pure"))
}
