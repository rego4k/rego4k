// The fuzz module. It compares rego4k with native OPA on generated and mutated cases. See `verification/fuzz/README.md`.
// It needs the opa binary in `<root>/.bench-tools/` (`./gradlew fetchBenchTools`) or in `OPA_BIN`.
// It writes the differences to `<root>/build/fuzz/`, `<root>/build/fuzz-gate/` or `<root>/build/fuzz-nightly/`.

import java.time.LocalDate
import java.time.format.DateTimeFormatter

plugins { id("library") }

val opaVersion = providers.gradleProperty("opaVersion").get()
val opaTestsDir = layout.buildDirectory.dir("opa-tests/$opaVersion") // `fetchOpaTests` (in `library.gradle.kts`) downloads these files.

/** Registers a task that runs the fuzzer. It writes to `<root>/build/<output>/`, and gives the fuzzer the [flags]. */
fun fuzzTask(name: String, description: String, output: String, flags: List<String>) = tasks.register<JavaExec>(name) {
    group = "verification"
    this.description = description
    dependsOn(tasks.named("fetchOpaTests"), "classes")
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("rego4k.fuzz.FuzzKt")
    maxHeapSize = "4g"
    jvmArgs("-Xss512m")
    val opa = System.getenv("OPA_BIN") ?: rootProject.file(".bench-tools/opa").absolutePath
    args(listOf(opa, opaTestsDir.get().asFile.absolutePath, rootProject.layout.buildDirectory.dir(output).get().asFile.absolutePath) + flags)
}

fuzzTask(
    "fuzz", "Compares rego4k with OPA on generated and mutated cases. Example: -Pseed=1 -Pcount=10000 (-Pslow for slow regex patterns)",
    "fuzz", listOf("seed", "count", "case", "mode", "workers", "slow").mapNotNull { p -> findProperty(p)?.let { "--$p=$it" } },
)

// The fuzz gate: a fixed set of generated cases (seed 1), compared with the known differences. The pre-commit hook
// (.githooks/pre-commit) runs it, so that a commit cannot add a difference from OPA. `-Pupdate` writes the list again.
fuzzTask(
    "fuzzGate", "Fails if rego4k has a difference from OPA that verification/fuzz/known-differences.txt does not list", "fuzz-gate",
    listOf("--seed=1", "--count=4500", "--known=${file("known-differences.txt").absolutePath}") +
        (if (providers.gradleProperty("update").isPresent) listOf("--update") else emptyList()),
)

// A run for a schedule, for example each night: 50000 programs with a new seed each day (the date, for example 20261130).
// It finds differences that the fixed seed of the gate does not find. `-Pseed` gives the seed of an earlier night again.
fuzzTask(
    "fuzzNightly", "Compares rego4k with OPA on 50000 generated programs, with the date as the seed", "fuzz-nightly",
    listOf("--seed=${findProperty("seed") ?: LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)}", "--count=50000"),
)
