// The fuzz module. It compares rego4k with native OPA on generated and mutated cases. See `.tools/fuzz/README.md`.
// It needs the opa binary in `<root>/.bench-tools/` (`./gradlew fetchBenchTools`) or in `OPA_BIN`.
// It writes the differences to `<root>/build/fuzz/`.

plugins { id("library") }

val opaVersion = providers.gradleProperty("opaVersion").get()
val opaTestsDir = layout.buildDirectory.dir("opa-tests/$opaVersion") // `fetchOpaTests` (in `library.gradle.kts`) downloads these files.

tasks.register<JavaExec>("fuzz") {
    group = "verification"
    description = "Compares rego4k with OPA on generated and mutated cases. Example: -Pseed=1 -Pcount=10000 (-Pslow for slow regex patterns)"
    dependsOn(tasks.named("fetchOpaTests"), "classes")
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("rego4k.fuzz.FuzzKt")
    maxHeapSize = "4g"
    jvmArgs("-Xss512m")
    val opa = System.getenv("OPA_BIN") ?: rootProject.file(".bench-tools/opa").absolutePath
    val flags = listOf("seed", "count", "case", "mode", "workers", "slow").mapNotNull { p -> findProperty(p)?.let { "--$p=$it" } }
    args(listOf(opa, opaTestsDir.get().asFile.absolutePath, rootProject.layout.buildDirectory.dir("fuzz").get().asFile.absolutePath) + flags)
}

// The fuzz gate: a fixed set of generated cases (seed 1), compared with the known differences. The pre-commit hook
// (.githooks/pre-commit) runs it, so that a commit cannot add a difference from OPA. `-Pupdate` writes the list again.
tasks.register<JavaExec>("fuzzGate") {
    group = "verification"
    description = "Fails if rego4k has a difference from OPA that .tools/fuzz/known-differences.txt does not list"
    dependsOn(tasks.named("fetchOpaTests"), "classes")
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("rego4k.fuzz.FuzzKt")
    maxHeapSize = "4g"
    jvmArgs("-Xss512m")
    val opa = System.getenv("OPA_BIN") ?: rootProject.file(".bench-tools/opa").absolutePath
    val update = if (providers.gradleProperty("update").isPresent) listOf("--update") else emptyList()
    args(
        listOf(opa, opaTestsDir.get().asFile.absolutePath, rootProject.layout.buildDirectory.dir("fuzz-gate").get().asFile.absolutePath) +
            listOf("--seed=1", "--count=10000", "--known=${file("known-differences.txt").absolutePath}") + update,
    )
}
