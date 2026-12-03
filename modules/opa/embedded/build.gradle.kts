plugins { id("library") }

// The module uses volatile parts of rego4k-core (`Rego4kVolatile`), for example `AstJson`. Thus the whole module opts in.
kotlin { compilerOptions { optIn.add("rego4k.optins.Rego4kVolatile") } }

dependencies {
    api(project(":opa-core"))
    implementation(project(":formatter"))
}
