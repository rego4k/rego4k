plugins { id("library") }

dependencies {
    api(project(":server-core"))
    api(project(":decisions-signing"))

    testImplementation(project(":server-policies"))
    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(project(":builtins-stdlib-provided"))
    testImplementation(project(":builtins-stdlib-impure"))
    testImplementation(libs.archunit)
    testImplementation(libs.okeydoke)
}
