// The policy debugger module (`packages/debugger`). It is a library, and also an application: a web server.
// `./gradlew :debugger:run` starts it on http://localhost:8181. `-Pport=<port>` chooses another port.
// The server reads the Datastar client and its stylesheet from `src/main/kotlin`, next to the Kotlin code that reads
// them. The `run` task runs in the directory of the module, so it finds them.

plugins {
    id("library")
    application
    `java-test-fixtures`
}

application {
    applicationName = "rego4k-debugger"
    mainClass.set("rego4k.debugger.MainKt")
}

tasks.named<JavaExec>("run") {
    workingDir = projectDir
    args(listOfNotNull(findProperty("port")?.toString()))
}

// The tests of the page run it in a headless browser: the WebKit engine of JavaFX (`WebView`) on Monocle, the headless
// platform of JavaFX. Maven Central has a jar of JavaFX for each platform, with the native libraries of the platform.
val javafxPlatform = System.getProperty("os.name").lowercase().let { os ->
    val arm = System.getProperty("os.arch") == "aarch64"
    when {
        os.startsWith("mac") -> if (arm) "mac-aarch64" else "mac"
        os.startsWith("windows") -> "win"
        else -> if (arm) "linux-aarch64" else "linux"
    }
}
val libs = versionCatalogs.named("libs")
dependencies {
    for (module in listOf("javafx-base", "javafx-graphics", "javafx-controls", "javafx-media", "javafx-web")) {
        "testImplementation"(variantOf(libs.findLibrary(module).get()) { classifier(javafxPlatform) })
    }
    "testImplementation"(libs.findLibrary("openjfx-monocle").get())
}

// `src/testFixtures/kotlin` holds `ExampleDebugger.kt`: a `main` that starts the debugger on a free port and opens the
// page with its example in a browser. Run it from an IDE, or with `./gradlew :debugger:runExample`.
tasks.register<JavaExec>("runExample") {
    group = "application"
    description = "Starts the debugger with its example and opens it in a browser"
    workingDir = projectDir
    classpath = sourceSets["testFixtures"].runtimeClasspath
    mainClass.set("rego4k.debugger.examples.ExampleDebuggerKt")
}
