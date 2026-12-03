// The command of tree shaking. `rego4k-cli-full` puts it in the `rego4k` jar. See the README.

plugins { id("library") }

dependencies {
    api(project(":cli-core"))
    api(project(":bundles-core"))
    implementation(project(":opa-command-line"))

    testImplementation(project(":builtins-stdlib-pure"))
}
