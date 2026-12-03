plugins { id("library") }

// The module declares volatile parts (`Rego4kVolatile`), and its files use them. Thus the whole
// module opts in.
kotlin { compilerOptions { optIn.add("rego4k.optins.Rego4kVolatile") } }

dependencies {
    api(project(":core"))

    testImplementation(libs.snakeyaml.engine)
    testImplementation(libs.archunit)
}
