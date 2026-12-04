plugins { id("library") }

// The module declares volatile parts (`Rego4kVolatile`), and its packages use them. Thus the whole
// module opts in.
kotlin { compilerOptions { optIn.add("rego4k.optins.Rego4kVolatile") } }

dependencies {
    api(project(":core"))

    testImplementation(project(":builtins-stdlib"))
    testImplementation(project(":builtins-re2"))
    testImplementation(libs.archunit)
}
