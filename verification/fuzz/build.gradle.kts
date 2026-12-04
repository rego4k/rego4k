// The fuzzer compares rego4k with native OPA on generated and mutated cases. See `README.md`.
// It needs the opa binary in `<root>/.bench-tools/` (`./gradlew fetchOpa`) or in `OPA_BIN`.
// It writes the differences to `<root>/build/fuzz/`, `<root>/build/fuzz-gate/` or `<root>/build/fuzz-nightly/`.

import rego4k.gradle.conformance.FetchOpaTests
import rego4k.gradle.fuzz.FuzzArguments
import rego4k.gradle.fuzz.KnownDifferences
import rego4k.gradle.fuzz.NightlySeed

plugins { id("library") }

val opa = layout.projectDirectory.file(providers.environmentVariable("OPA_BIN").orElse(rootDir.resolve(".bench-tools/opa").path))
val opaTestsDir = tasks.named<FetchOpaTests>("fetchOpaTests").flatMap { it.directory }

/**
 * Registers a task that runs the fuzzer. It writes to `<root>/build/<output>/`, and gives the fuzzer the [flags]. The
 * [extraFlags] come after the [flags].
 */
fun fuzzTask(name: String, description: String, output: String, flags: List<String>, vararg extraFlags: CommandLineArgumentProvider) =
    tasks.register<JavaExec>(name) {
        group = "verification"
        this.description = description
        classpath = sourceSets.main.get().runtimeClasspath
        mainClass.set("rego4k.fuzz.FuzzKt")
        maxHeapSize = "4g"
        jvmArgs("-Xss512m")
        argumentProviders.add(FuzzArguments(opa, opaTestsDir, rootProject.layout.buildDirectory.dir(output), flags))
        argumentProviders.addAll(extraFlags)
    }

fuzzTask(
    "fuzz", "Compares rego4k with OPA on generated and mutated cases. Example: -Pseed=1 -Pcount=10000 (-Pslow for slow regex patterns)",
    "fuzz", listOf("seed", "count", "case", "mode", "workers", "slow").mapNotNull { p -> findProperty(p)?.let { "--$p=$it" } },
)

// The fuzz gate: a fixed set of generated cases (seed 1), compared with the known differences. The pre-commit hook
// (.githooks/pre-commit) runs it, so that a commit cannot add a difference from OPA. `-Pupdate` writes the list again.
// The result of the gate depends only on its inputs: the classes, the opa binary, the suite and the known differences.
// Thus Gradle skips the gate if the inputs did not change, or takes its result from the build cache. With `-Pupdate`,
// the gate writes a source file. Then the task has no outputs, and it always runs.
val update = providers.gradleProperty("update").isPresent
fuzzTask(
    "fuzzGate", "Fails if rego4k has a difference from OPA that verification/fuzz/known-differences.txt does not list", "fuzz-gate",
    emptyList(), KnownDifferences(layout.projectDirectory.file("known-differences.txt"), update),
).configure {
    if (!update) {
        outputs.dir(rootProject.layout.buildDirectory.dir("fuzz-gate"))
        outputs.cacheIf("the gate is deterministic") { true }
    }
}

// A run for a schedule, for example each night: 50000 programs with a new seed each day (the date, for example 20261130).
// It finds differences that the fixed seed of the gate does not find. `-Pseed` gives the seed of an earlier night again.
fuzzTask(
    "fuzzNightly", "Compares rego4k with OPA on 50000 generated programs, with the date as the seed", "fuzz-nightly",
    listOf("--count=50000"), NightlySeed(providers.gradleProperty("seed").orNull),
)

dependencies {
    implementation(project(":builtins-stdlib-pure"))
    implementation(project(":builtins-stdlib-provided"))
    implementation(project(":builtins-stdlib-impure"))
    implementation(project(":builtins-yaml"))
    implementation(project(":builtins-re2"))
    implementation(libs.snakeyaml.engine)
}
