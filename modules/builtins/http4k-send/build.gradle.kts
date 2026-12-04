plugins { id("library") }

// The module declares volatile parts (`Rego4kVolatile`), and its packages use them. Thus the whole
// module opts in.
kotlin { compilerOptions { optIn.add("rego4k.optins.Rego4kVolatile") } }

dependencies {
    api(project(":core"))
    implementation(project(":builtins-stdlib-pure"))
    api(libs.http4k.core)

    testImplementation(project(":builtins-re2"))
    testImplementation(project(":builtins-yaml"))
    testImplementation(libs.snakeyaml.engine)
    testImplementation(libs.archunit)
}
