plugins { id("library") }

dependencies {
    api(project(":server-core"))
    api(project(":signing-signer"))

    testImplementation(project(":server-policies"))
    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(project(":builtins-stdlib-provided"))
    testImplementation(project(":builtins-stdlib-impure"))
    testImplementation(libs.archunit)
    testImplementation(libs.okeydoke)
}
