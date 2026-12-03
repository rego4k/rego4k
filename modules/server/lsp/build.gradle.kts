// The language server is a library, and also an application that an editor starts.
// `./gradlew :server-lsp:installDist` writes the start script `modules/server/lsp/build/install/rego4k-lsp/bin/rego4k-lsp`.

plugins {
    id("library")
    application
}

application {
    applicationName = "rego4k-lsp"
    mainClass.set("rego4k.lsp.MainKt")
}

// The module declares volatile parts (`Rego4kVolatile`), and its packages use them. Thus the whole
// module opts in.
kotlin { compilerOptions { optIn.add("rego4k.optins.Rego4kVolatile") } }

dependencies {
    api(project(":core"))
    api(libs.lsp4j)
    implementation(project(":formatter"))
    implementation(project(":builtins-stdlib-pure"))
    implementation(project(":builtins-stdlib-provided"))
    implementation(project(":builtins-stdlib-impure"))
    implementation(project(":builtins-yaml"))

    testImplementation(libs.snakeyaml.engine)
    testImplementation(libs.archunit)
}
