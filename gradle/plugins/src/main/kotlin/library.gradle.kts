// The conventions for each rego4k module: Kotlin on JVM 21, names, JUnit, and the OPA conformance suite
// for tests. The build file of a module only lists its dependencies.

import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import java.util.concurrent.Callable

plugins {
    id("org.jetbrains.kotlin.jvm")
    `java-library`
}

group = "rego4k"
version = "0.1.0-SNAPSHOT"
base.archivesName = "rego4k-${project.name}"

kotlin {
    jvmToolchain(21)
    compilerOptions {
        // All warnings, including the extra checks (unused variables, redundant code, ...), stop the build.
        extraWarnings.set(true)
        allWarningsAsErrors.set(true)
    }
}

val libs = versionCatalogs.named("libs")
dependencies {
    testImplementation(platform(libs.findLibrary("junit-bom").get()))
    testImplementation(libs.findLibrary("junit-jupiter").get())
    testRuntimeOnly(libs.findLibrary("junit-platform-launcher").get())
}

// --- OPA conformance suite: the YAML test cases of OPA `opaVersion` (gradle.properties) ---------------
val opaVersion = providers.gradleProperty("opaVersion").get()
val opaTestsDir = layout.buildDirectory.dir("opa-tests/$opaVersion")

val fetchOpaTests by tasks.registering {
    description = "Downloads the OPA YAML conformance test cases for $opaVersion"
    val out = opaTestsDir
    outputs.dir(out)
    doLast {
        val dir = out.get().asFile
        val tarball = File(temporaryDir, "opa.tar.gz")
        uri("https://codeload.github.com/open-policy-agent/opa/tar.gz/refs/tags/$opaVersion")
            .toURL().openStream().use { input -> tarball.outputStream().use { input.copyTo(it) } }
        dir.deleteRecursively(); dir.mkdirs()
        val proc = ProcessBuilder(
            "tar", "-xzf", tarball.absolutePath, "-C", dir.absolutePath,
            "--strip-components=6", "opa-${opaVersion.removePrefix("v")}/v1/test/cases/testdata/v1"
        ).inheritIO().start()
        check(proc.waitFor() == 0) { "failed to extract OPA test cases" }
    }
}

tasks.test {
    useJUnitPlatform()
    // Only the module with the conformance tests needs the suite.
    if (file("src/test/kotlin/rego4k/OpaConformanceTest.kt").exists()) dependsOn(fetchOpaTests)
    systemProperty("opa.tests.dir", opaTestsDir.get().asFile.absolutePath)
    maxHeapSize = "2g"
    testLogging { events("failed"); exceptionFormat = TestExceptionFormat.SHORT }
}

// --- Unused code ---------------------------------------------------------------------------------
// The compiler does not report unused declarations that are not local. This check (.tools/unused-code) does:
// a declaration of this module must have a use somewhere in the build, in main code, tests or the benchmark.
val unusedCode by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Fails if a declaration in the main code of this module has no use in the build"
    val tool = project(":unused-code")
    val sourceSetsOf = { p: Project -> p.extensions.findByType<SourceSetContainer>()?.toList().orEmpty() }
    val allClasses = files(Callable { rootProject.subprojects.flatMap { p -> sourceSetsOf(p).map { it.output.classesDirs } } })
    val allClasspaths = files(Callable { rootProject.subprojects.flatMap { p -> sourceSetsOf(p).map { it.runtimeClasspath } } })
    val checked = sourceSets.main.get().output.classesDirs
    classpath = files(Callable { tool.extensions.getByType<SourceSetContainer>()["main"].runtimeClasspath })
    mainClass.set("rego4k.unused.UnusedCodeKt")
    inputs.files(checked, allClasses)
    argumentProviders.add(CommandLineArgumentProvider { listOf(checked.asPath, allClasses.asPath, allClasspaths.asPath) })
}
tasks.check { dependsOn(unusedCode) }

// --- Debug helpers, for modules whose tests define them -------------------------------------------
fun testMain(name: String, mainClass: String, source: String, description: String, args: () -> List<String>) {
    if (!file("src/test/kotlin/$source").exists()) return
    tasks.register<JavaExec>(name) {
        this.description = description
        dependsOn("testClasses", fetchOpaTests)
        classpath = sourceSets.test.get().runtimeClasspath
        this.mainClass.set(mainClass)
        args(args())
    }
}
testMain("opaCase", "rego4k.OpaCaseKt", "rego4k/OpaCase.kt",
    "Prints the compiled rules and the result of one conformance case. Example: -Pnote='aggregates/count'") {
    listOf(opaTestsDir.get().asFile.absolutePath, (findProperty("note") ?: "").toString())
}
testMain("regoEval", "rego4k.RegoEvalKt", "rego4k/RegoEval.kt", "Evaluates a query and prints the bindings. Example: -Pq='1 + 1'") {
    listOf((findProperty("q") ?: "").toString())
}
