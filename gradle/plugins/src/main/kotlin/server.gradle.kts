// The decision server module (`packages/server/policies`). It is a library, and also an application: `./gradlew :server-policies:run
// --args="<bundle> <port> <private key PEM> <certificate chain PEM> <algorithm>"` starts it. Gradle runs it in the
// directory of the module, so give absolute paths. See its README.

plugins {
    id("library")
    application
}

application {
    applicationName = "rego4k-server"
    mainClass.set("rego4k.server.MainKt")
}
