plugins { id("library") }

dependencies {
    api(project(":opa-core"))

    testImplementation(project(":builtins-re2"))
    testImplementation(project(":builtins-stdlib-pure"))
}
