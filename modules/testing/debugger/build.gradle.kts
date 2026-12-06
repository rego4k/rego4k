plugins { id("library") }

// The debugger session uses `Signals.of` and `SourceFile` (volatile parts of `rego4k-server-debugger`).
kotlin { compilerOptions { optIn.add("rego4k.optins.Rego4kVolatile") } }

// `rego4k-testing-junit` discovers `RegoTestDebugger` through `META-INF/services/rego4k.testing.junit.RegoTestFailureHandler`.
val serviceFiles = tasks.register<Sync>("serviceFiles") {
    description = "Copies the RegoTestFailureHandler service file to META-INF/services"
    from("src/main/kotlin/rego4k/testing/debugger/rego4k.testing.junit.RegoTestFailureHandler")
    into(layout.buildDirectory.dir("service-files/META-INF/services"))
}
sourceSets.named("main") { output.dir(mapOf("builtBy" to serviceFiles), layout.buildDirectory.dir("service-files")) }

dependencies {
    api(project(":testing-junit"))
    api(project(":server-debugger"))

    testImplementation(project(":builtins-re2"))
    testImplementation(project(":builtins-stdlib-pure"))
}
