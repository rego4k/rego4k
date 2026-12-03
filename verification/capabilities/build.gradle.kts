// The contract tests of the capabilities of OPA (`modules/opa`): one suite of cases, run against each engine. See `README.md`.

plugins { id("library") }

dependencies {
    testImplementation(project(":opa-command-line"))
}
