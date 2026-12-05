// The conventions for each rego4k module: Kotlin on JVM 21, names, JUnit, the OPA conformance suite for tests, and
// the Maven publication of each module in `modules`. Thus most module build
// files hold only dependencies.

import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import rego4k.gradle.arguments.DirectoryArgument
import rego4k.gradle.checks.PackageSize
import rego4k.gradle.checks.PackageTree
import rego4k.gradle.checks.Readmes
import rego4k.gradle.checks.UnusedCode
import rego4k.gradle.checks.UnusedImports
import rego4k.gradle.conformance.FetchOpaTests
import rego4k.gradle.interop.JavaInterop
import java.util.concurrent.Callable

plugins {
    id("org.jetbrains.kotlin.jvm")
    `java-library`
}

base.archivesName = "rego4k-${project.name}"
// A module can read its version from the manifest of its jar, for example the provenance of rego4k-server-policies.
tasks.named<Jar>("jar") { manifest { attributes("Implementation-Version" to project.version) } }

kotlin {
    jvmToolchain(21)
    compilerOptions {
        // All warnings, including the extra checks (unused variables, redundant code, ...), stop the build.
        extraWarnings.set(true)
        allWarningsAsErrors.set(true)
    }
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
dependencies {
    testImplementation(platform(libs.findLibrary("junit-bom").get()))
    testImplementation(libs.findLibrary("junit-jupiter").get())
    testRuntimeOnly(libs.findLibrary("junit-platform-launcher").get())
}
// The Kotlin plugin 2.4.21 uses a version of Bouncy Castle with known vulnerabilities for its signing tasks. The plugin
// makes the configuration after this script runs.
configurations.matching { it.name == "kotlinBouncyCastleConfiguration" }.configureEach {
    dependencyConstraints.add(project.dependencies.constraints.create("org.bouncycastle:bcprov-jdk18on:1.85"))
}

// --- OPA conformance suite: the YAML test cases of OPA `opaVersion` (gradle.properties) ---------------
val opaVersion = providers.gradleProperty("opaVersion").get()
val opaTestsDir = layout.buildDirectory.dir("opa-tests/$opaVersion")

val fetchOpaTests = tasks.register<FetchOpaTests>("fetchOpaTests") {
    description = "Downloads the OPA YAML conformance test cases for $opaVersion"
    release.set(opaVersion)
    directory.set(opaTestsDir)
}

tasks.test {
    useJUnitPlatform()
    // The files next to the tests that the tests read, for example YAML cases and example bundles. They are not Kotlin
    // sources, so Gradle does not see them as inputs unless this line declares them. Without it, a test can stay up to date
    // after one of these files changes.
    inputs.files(fileTree("src/test/kotlin") { exclude("**/*.kt") }).withPropertyName("testFiles").withPathSensitivity(PathSensitivity.RELATIVE)
    // A test can compare the README of the module with the code, for example a diagram of the package dependencies.
    inputs.files("README.md").withPropertyName("readme").withPathSensitivity(PathSensitivity.RELATIVE)
    // Some tests compare rego4k with the opa binary in `OPA_BIN` or in `.bench-tools/opa`. If there is no binary, they do not run.
    // Thus the binary is an input: a result from the build cache is valid only for the same binary.
    inputs.files(providers.environmentVariable("OPA_BIN").orElse(rootDir.resolve(".bench-tools/opa").path))
        .withPropertyName("opa").withPathSensitivity(PathSensitivity.NONE)
    // Only the modules whose tests read the suite need it. The names of these tests start with `Opa`, for example `OpaConformanceTest`.
    if (!fileTree("src/test/kotlin") { include("**/Opa*Test.kt") }.isEmpty) {
        jvmArgumentProviders.add(DirectoryArgument("opa.tests.dir", fetchOpaTests.flatMap { it.directory }))
    }
    maxHeapSize = "2g"
    testLogging { events("failed"); exceptionFormat = TestExceptionFormat.SHORT }
}

// --- Checks ----------------------------------------------------------------------------------------
// The checks of `./gradlew check` that are not tests. The KDoc of each task class tells what it checks.
val unusedCode = tasks.register<UnusedCode>("unusedCode") {
    val tool = project(":unused-code")
    val sourceSetsOf = { p: Project -> p.extensions.findByType<SourceSetContainer>()?.toList().orEmpty() }
    classpath = files(Callable { tool.extensions.getByType<SourceSetContainer>()["main"].runtimeClasspath })
    checkedClasses.from(sourceSets.main.get().output.classesDirs)
    allClasses.from(Callable { rootProject.subprojects.flatMap { p -> sourceSetsOf(p).map { it.output.classesDirs } } })
    allClasspaths.from(Callable { rootProject.subprojects.flatMap { p -> sourceSetsOf(p).map { it.runtimeClasspath } } })
}
val packageSize = tasks.register<PackageSize>("packageSize") {
    allowList.set(rootProject.layout.projectDirectory.file("large-packages.txt"))
}
val readmes = tasks.register<Readmes>("readmes") {
    rootDirectory.set(rootProject.layout.projectDirectory)
    directories.set(generateSequence(projectDir) { it.parentFile }.takeWhile { it != rootDir }.map { it.relativeTo(rootDir).invariantSeparatorsPath }.toList())
}
val unusedImports = tasks.register<UnusedImports>("unusedImports")
tasks.check { dependsOn(unusedCode, packageSize, readmes, unusedImports) }

// modules/README.md shows a tree of the main packages of each module in `modules`.
val modulesDir = rootDir.resolve("modules")
if (projectDir.startsWith(modulesDir)) {
    val packageTree = tasks.register<PackageTree>("packageTree") {
        readme.set(rootProject.layout.projectDirectory.file("modules/README.md"))
        module.set(projectDir.relativeTo(modulesDir).invariantSeparatorsPath)
        modules.set(rootProject.subprojects.map { it.projectDir }.filter { it.startsWith(modulesDir) }.map { it.relativeTo(modulesDir).invariantSeparatorsPath })
    }
    val javaInterop = tasks.register<JavaInterop>("javaInterop") {
        val tool = project(":unused-code")
        classpath = files(Callable { tool.extensions.getByType<SourceSetContainer>()["main"].runtimeClasspath })
        checkedClasses.from(sourceSets.main.get().output.classesDirs)
    }
    tasks.check { dependsOn(packageTree, javaInterop) }
    apply(plugin = "published")
}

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
