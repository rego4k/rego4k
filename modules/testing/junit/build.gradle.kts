plugins { id("library") }

// The engine uses `RegoTestRunner.parse` and single-test `RegoTestRunner.run` (volatile parts of `rego4k-testing-core`).
kotlin { compilerOptions { optIn.add("rego4k.optins.Rego4kVolatile") } }

// JUnit Platform discovers `RegoTestEngine` through `META-INF/services/org.junit.platform.engine.TestEngine`.
val serviceFiles = tasks.register<Sync>("serviceFiles") {
    description = "Copies the JUnit TestEngine service file to META-INF/services"
    from("src/main/kotlin/rego4k/testing/junit/engine/org.junit.platform.engine.TestEngine")
    into(layout.buildDirectory.dir("service-files/META-INF/services"))
}
sourceSets.named("main") { output.dir(mapOf("builtBy" to serviceFiles), layout.buildDirectory.dir("service-files")) }

dependencies {
    api(project(":testing-core"))
    api(platform(libs.junit.bom))
    api(libs.junit.jupiter.api)
    api(libs.junit.platform.engine)

    testImplementation(project(":builtins-re2"))
    testImplementation(project(":builtins-stdlib-pure"))
}
