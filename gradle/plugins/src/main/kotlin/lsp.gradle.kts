// The language server module (`packages/lsp`). It is a library, and also an application that an editor starts.
// `./gradlew :lsp:installDist` writes the start script `packages/lsp/build/install/rego4k-lsp/bin/rego4k-lsp`.

plugins {
    id("library")
    application
}

application {
    applicationName = "rego4k-lsp"
    mainClass.set("rego4k.lsp.MainKt")
}
