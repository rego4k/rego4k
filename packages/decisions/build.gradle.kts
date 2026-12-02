plugins { id("decisions") }

dependencies {
    api(project(":bundles-core"))
    api(project(":signing"))

    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(project(":builtins-stdlib-impure"))
    testImplementation(libs.archunit)
}
