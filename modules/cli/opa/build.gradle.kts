// The commands of `opa` that rego4k shares with OPA. `rego4k-cli-full` puts them in the `rego4k` jar. See the README.

plugins { id("library") }

dependencies {
    api(project(":cli-core"))
    api(project(":opa-embedded"))
    implementation(project(":testing-core"))
    implementation(libs.diff.match.patch)

    // The comparison with opa runs the commands with OPA's builtins.
    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(project(":builtins-stdlib-provided"))
    testImplementation(project(":builtins-stdlib-impure"))
    testImplementation(project(":builtins-yaml"))
}
