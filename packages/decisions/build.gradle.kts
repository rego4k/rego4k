plugins { id("decisions") }

dependencies {
    api(project(":bundles-core"))
    api(project(":signing"))

    testImplementation(project(":builtins-stdlib"))
    testImplementation(project(":builtins-impure"))
    testImplementation(libs.archunit)
}
