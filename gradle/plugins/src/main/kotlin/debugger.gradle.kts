// The policy debugger module (`packages/debugger`). It is a library, and also an application: a web server.
// `./gradlew :debugger:run` starts it on http://localhost:8181. `-Pport=<port>` chooses another port.
// The server reads its pages from `src/main/kotlin`, next to the Kotlin code that serves them. The `run` task runs
// in the directory of the module, so it finds them.

plugins {
    id("library")
    application
}

application {
    applicationName = "rego4k-debugger"
    mainClass.set("rego4k.debugger.MainKt")
}

tasks.named<JavaExec>("run") {
    workingDir = projectDir
    args(listOfNotNull(findProperty("port")?.toString()))
}
