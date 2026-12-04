plugins { id("library") }

// The module declares volatile parts (`Rego4kVolatile`), and its packages use them. Thus the whole
// module opts in.
kotlin { compilerOptions { optIn.add("rego4k.optins.Rego4kVolatile") } }

dependencies {
    api(project(":server-core"))
    api(project(":signing-signer"))

    testImplementation(project(":builtins-re2"))
    testImplementation(project(":server-policies"))
    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(project(":builtins-stdlib-provided"))
    testImplementation(project(":builtins-stdlib-impure"))
    testImplementation(libs.archunit)
    testImplementation(libs.okeydoke)
}
