plugins { id("library") }

dependencies {
    api(project(":opa-core"))

    testImplementation(project(":builtins-stdlib-pure"))
}
