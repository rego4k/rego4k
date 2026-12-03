plugins { id("library") }

dependencies {
    api(project(":bundles-core"))

    testImplementation(project(":builtins-stdlib-pure"))
}
