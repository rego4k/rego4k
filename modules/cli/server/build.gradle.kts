// The command of the decision server, as `opa run --server`. `rego4k-cli-full` puts it in the `rego4k` jar. See the README.

plugins { id("library") }

dependencies {
    api(project(":cli-core"))
    api(project(":server-all"))
    implementation(project(":cli-opa"))
    implementation(project(":cli-decision-signing"))

    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(project(":builtins-stdlib-provided"))
    testImplementation(project(":builtins-stdlib-impure"))
}
