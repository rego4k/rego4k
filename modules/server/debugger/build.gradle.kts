// The policy debugger is a library, and also an application: a web server.
// `./gradlew :server-debugger:run` starts it on http://localhost:8181. `-Pport=<port>` chooses another port.

plugins {
    id("library")
    application
    `java-test-fixtures`
}

application {
    applicationName = "rego4k-debugger"
    mainClass.set("rego4k.debugger.MainKt")
}

// The module declares volatile parts (`Rego4kVolatile`), and its packages use them. Thus the whole
// module opts in.
kotlin { compilerOptions { optIn.add("rego4k.optins.Rego4kVolatile") } }

// The Datastar client and the stylesheet are in `src/main/kotlin`, next to the Kotlin code that reads them. The module
// has no `resources` source set. This task copies them to an output directory of the main source set. Thus the classes,
// the jar and the tests have them, and the server reads them from the classpath in any working directory.
val pageFiles = tasks.register<Sync>("pageFiles") {
    description = "Copies the JavaScript and the CSS of the page to the classpath"
    from("src/main/kotlin") { include("**/*.js", "**/*.css") }
    includeEmptyDirs = false
    into(layout.buildDirectory.dir("page-files"))
}
sourceSets.named("main") { output.dir(mapOf("builtBy" to pageFiles), layout.buildDirectory.dir("page-files")) }

tasks.named<JavaExec>("run") {
    args(listOfNotNull(findProperty("port")?.toString()))
}

// The tests of the page run it in a headless browser (`Browser` in the test fixtures): the WebKit engine of JavaFX
// (`WebView`) on Monocle, the headless platform of JavaFX. The tests of the site use the same browser.
// Maven Central has a jar of JavaFX for each platform, with the native libraries of the platform.
val javafxPlatform = System.getProperty("os.name").lowercase().let { os ->
    val arm = System.getProperty("os.arch") == "aarch64"
    when {
        os.startsWith("mac") -> if (arm) "mac-aarch64" else "mac"
        os.startsWith("windows") -> "win"
        else -> if (arm) "linux-aarch64" else "linux"
    }
}

dependencies {
    api(project(":core"))
    api(project(":server-core"))
    api(libs.http4k.core)
    api(libs.kotlinx.html)
    implementation(libs.http4k.web.datastar)
    implementation(libs.http4k.api.openapi)
    implementation(libs.http4k.format.kondor.json)
    implementation(project(":builtins-stdlib-pure"))
    implementation(project(":builtins-stdlib-provided"))
    implementation(project(":builtins-stdlib-impure"))
    implementation(project(":builtins-yaml"))

    testImplementation(project(":builtins-http4k-send"))
    testImplementation(project(":server-policies"))
    testImplementation(libs.http4k.testing.webdriver.datastar)
    testImplementation(libs.archunit)
    testImplementation(libs.okeydoke)
    testImplementation(libs.snakeyaml.engine)
    testImplementation(libs.graal.polyglot)
    testImplementation(libs.graal.js)
    for (javafx in listOf(libs.javafx.base, libs.javafx.graphics, libs.javafx.controls, libs.javafx.media, libs.javafx.web)) {
        testFixturesImplementation(variantOf(javafx) { classifier(javafxPlatform) })
    }
    testFixturesImplementation(libs.openjfx.monocle)
}

// `src/testFixtures/kotlin` holds `ExampleDebugger.kt`: a `main` that starts the debugger on a free port and opens the
// page with its example in a browser. It also holds `Browser`, the headless browser of the tests. Run it from an IDE, or with `./gradlew :server-debugger:runExample`.
tasks.register<JavaExec>("runExample") {
    group = "application"
    description = "Starts the debugger with its example and opens it in a browser"
    classpath = sourceSets["testFixtures"].runtimeClasspath
    mainClass.set("rego4k.debugger.examples.ExampleDebuggerKt")
}
// The test fixtures are for the tests and the example. The publication does not include them.
for (variant in listOf("testFixturesApiElements", "testFixturesRuntimeElements")) {
    (components["java"] as AdhocComponentWithVariants).withVariantsFromConfiguration(configurations[variant]) { skip() }
}
