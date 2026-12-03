// The language server module (`packages/server/lsp`). It is a library, and also an application that an editor starts.
// `./gradlew :server-lsp:installDist` writes the start script `packages/server/lsp/build/install/rego4k-lsp/bin/rego4k-lsp`.

plugins {
    id("library")
    application
}

application {
    applicationName = "rego4k-lsp"
    mainClass.set("rego4k.lsp.MainKt")
}
