plugins { id("library") }

// The runner makes a query of each test from its compiled form (`Rego.Policy.Prepared`, a volatile part), so that the
// trace and the errors are the trace and the errors of OPA's query. Thus the whole module opts in.
kotlin { compilerOptions { optIn.add("rego4k.optins.Rego4kVolatile") } }

dependencies {
    api(project(":bundles-core"))

    testImplementation(project(":builtins-re2"))
    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(project(":builtins-stdlib-provided"))
    testImplementation(project(":builtins-stdlib-impure"))
    testImplementation(project(":builtins-yaml"))
}
