plugins {
    id("library")
    // The default design tokens of the pages, `styles/tokens.css`, go to the classpath.
    id("page-files")
}

// The module declares volatile parts (`Rego4kVolatile`), and its packages use them. Thus the whole
// module opts in.
kotlin { compilerOptions { optIn.add("rego4k.optins.Rego4kVolatile") } }

dependencies {
    api(project(":core"))
    api(project(":signing-verifier"))
    api(project(":bundles-core"))
    api(libs.http4k.core)
    api(libs.http4k.api.openapi)
    implementation(libs.http4k.format.kondor.json)

    testImplementation(project(":builtins-re2"))
    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(libs.archunit)
}
