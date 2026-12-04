// The contract tests of the capabilities of OPA (`modules/opa`): one suite of cases, run against each engine. See `README.md`.

plugins { id("library") }

dependencies {
    testImplementation(project(":builtins-re2"))
    testImplementation(project(":opa-command-line"))
    testImplementation(project(":opa-embedded"))
    testImplementation(project(":opa-server"))
    testImplementation(project(":server-policies"))
    testImplementation(libs.http4k.client.okhttp)
    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(project(":builtins-yaml"))
}
