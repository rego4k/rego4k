plugins { id("decisions") }

dependencies {
    api(project(":decisions-verification"))
    api(project(":bundles-core"))

    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(project(":builtins-stdlib-provided"))
    testImplementation(project(":builtins-stdlib-impure"))
    testImplementation(libs.archunit)
}
