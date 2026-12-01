plugins { id("decisions") }

dependencies {
    api(project(":bundles-core"))
    api(project(":signing"))

    testImplementation(project(":builtins-stdlib"))
    testImplementation(libs.archunit)
}
