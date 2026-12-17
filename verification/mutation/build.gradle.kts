// This module runs PIT on the main code of rego4k-core, rego4k-builtins-stdlib-pure and rego4k-bundles-core. See "Mutation testing" in
// site/content/pages/verification.md. `./gradlew pitest` writes the report to verification/mutation/build/reports/pitest/.
// `-Pmutate=rego4k.values.*` mutates only the classes that match the pattern. `-Pshard=3/50` mutates one shard (see [shard]).
//
// PIT runs these tests against each mutant: the tests of core, stdlib, provided and impure (rego4k-builtins-stdlib-impure
// has the conformance suite and the cases of rego4k, because its tests have the full library), and the fuzz gate
// (`FuzzGateTest` in this module). PIT runs the tests that cover a mutant from the fastest to the slowest, and stops at
// the first test that fails. Thus the slow fuzz gate runs only for the mutants that the other tests do not kill.

import info.solidsoft.gradle.pitest.PitestPluginExtension
import info.solidsoft.gradle.pitest.PitestTask

// The build of the convention plugins (`gradle/plugins`) has the PIT plugin on its classpath. A `plugins` block cannot
// find it there by its id without a version. Thus this script applies it after `library`.
plugins { id("library") }
apply(plugin = "info.solidsoft.pitest")

val mutated = listOf(":core", ":builtins-stdlib-pure", ":bundles-core").map { project(it) }
val impure = project(":builtins-stdlib-impure")
val tested = mutated + project(":builtins-stdlib-provided") + impure
tested.forEach { evaluationDependsOn(it.path) }
fun Project.sourceSet(name: String) = extensions.getByType<SourceSetContainer>()[name]

// The tests of the tested modules go on the test classpath of this module. PIT finds the tests in each directory of the classpath.
dependencies {
    tested.forEach { testRuntimeOnly(it.sourceSet("test").output + it.sourceSet("test").runtimeClasspath) }
    testImplementation(project(":fuzz"))
}

// The tests of this module run the fuzz gate, which needs the opa binary. `check` must not need it. Thus only `pitest` runs them.
tasks.test { enabled = false }

val opaVersion = providers.gradleProperty("opaVersion").get()
configure<PitestPluginExtension> {
    pitestVersion.set(libs.versions.pitest.asProvider())
    junit5PluginVersion.set(libs.versions.pitest.junit5)
    // Without this line, PIT runs only the tests in the packages of the mutated classes.
    targetTests.set(listOf("rego4k.*"))
    additionalMutableCodePaths.set(mutated.flatMap { it.sourceSet("main").output.classesDirs.files })
    // The ArchUnit tests read the bytecode. They do not run the code, so they cannot find a mutant.
    // PIT runs each case of a test factory alone, and then `OpaPartialEvaluationTest` starts OPA 2000 times for each case. The
    // fuzz gate compares the partial evaluation with OPA too.
    excludedTestClasses.set(listOf("*PackageDependenciesTest", "*OpaPartialEvaluationTest"))
    // Each thread runs a JVM for the tests, and the fuzz gate in it runs 2 OPA servers. 2 threads fit a runner with 4 cores.
    threads.set(2)
    outputFormats.set(listOf("HTML", "XML"))
    timestampedReports.set(false)
    jvmArgs.set(listOf(
        "-Xmx2g",
        "-Dopa.tests.dir=${impure.layout.buildDirectory.dir("opa-tests/$opaVersion").get().asFile}",
        "-Dopa.report=${layout.buildDirectory.file("opa-report.tsv").get().asFile}",
        "-Dfuzz.opa=${System.getenv("OPA_BIN") ?: rootProject.file(".bench-tools/opa").absolutePath}",
        "-Dfuzz.gate=${project(":fuzz").file("known-differences.txt").absolutePath}",
        "-Dfuzz.signing.certificates=${project(":fuzz").file("src/main/kotlin/rego4k/fuzz/signing/certificates").absolutePath}",
        "-Dbundle.test.examples=${project(":bundles-core").file("src/test/kotlin/rego4k/bundles/examples").absolutePath}",
    ))
}
tasks.named<PitestTask>("pitest") {
    // A provider, because the classes of a shard exist only after the compile. The configuration cache would compute the
    // value before the compile.
    notCompatibleWithConfigurationCache("the classes of a shard exist only after the compile")
    targetClasses.set(provider { (findProperty("shard") as String?)?.let(::shard) ?: listOf((findProperty("mutate") as String?) ?: "rego4k.*") })
    // The tests of impure read the cases of rego4k from a path in the impure module.
    workingDir = impure.projectDir
    dependsOn(impure.tasks.named("fetchOpaTests"))
    tested.forEach { dependsOn(it.tasks.named("testClasses")) }
}

/**
 * The patterns of the classes of the shard `k/n` (k from 0 to n - 1). The outer classes of the mutated modules, sorted
 * by name, make n shards with about the same size of bytecode. A class is in shard (size of the classes before it) * n /
 * (size of all the classes). Thus each class is in exactly one shard. All the classes take too long for one night, so
 * the nightly build mutates one shard each night.
 */
fun shard(spec: String): List<String> {
    val (k, n) = spec.split('/').map { it.toLong() }
    val sizes = sortedMapOf<String, Long>()
    for (dir in mutated.flatMap { it.sourceSet("main").output.classesDirs.files }) {
        dir.walk().filter { it.extension == "class" }.forEach { file ->
            val outer = file.relativeTo(dir).invariantSeparatorsPath.removeSuffix(".class").replace('/', '.').substringBefore('$')
            sizes[outer] = (sizes[outer] ?: 0) + file.length()
        }
    }
    val total = sizes.values.sum()
    var before = 0L
    val classes = mutableListOf<String>()
    for ((name, size) in sizes) {
        if (before * n / total == k) classes += listOf(name, "$name\$*")
        before += size
    }
    return classes
}
