plugins { id("signer") }

dependencies {
    api(project(":signing-verifier"))
    api(project(":bundles-core"))

    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(project(":builtins-stdlib-provided"))
    testImplementation(project(":builtins-stdlib-impure"))
    testImplementation(libs.archunit)
}
