plugins { id("library") }

// The module declares volatile parts (`Rego4kVolatile`), and its packages use them. Thus the whole
// module opts in.
kotlin { compilerOptions { optIn.add("rego4k.optins.Rego4kVolatile") } }

dependencies {
    api(project(":server-core"))
    implementation(libs.http4k.format.kondor.json)

    testImplementation(project(":builtins-re2"))
    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(project(":builtins-stdlib-provided"))
    testImplementation(project(":builtins-stdlib-impure"))
    testImplementation(project(":builtins-http4k-send"))
    testImplementation(project(":builtins-yaml"))
    testImplementation(libs.http4k.client.okhttp)
    testImplementation(libs.archunit)
    testImplementation(libs.okeydoke)
}
