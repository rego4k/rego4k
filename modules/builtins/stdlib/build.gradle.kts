plugins { id("library") }

dependencies {
    api(project(":builtins-stdlib-pure"))
    api(project(":builtins-stdlib-provided"))
    api(project(":builtins-stdlib-impure"))
    api(project(":builtins-yaml"))

    testImplementation(project(":builtins-re2"))
}
