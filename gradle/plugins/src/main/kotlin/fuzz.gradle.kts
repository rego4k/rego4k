// The fuzz module. It compares rego4k with native OPA on generated and mutated cases. See `.tools/fuzz/README.md`.
// It needs the opa binary in `<root>/.bench-tools/` (`./gradlew fetchBenchTools`) or in `OPA_BIN`.
// It writes the differences to `<root>/build/fuzz/`.

plugins { id("library") }

val opaVersion = providers.gradleProperty("opaVersion").get()
val opaTestsDir = layout.buildDirectory.dir("opa-tests/$opaVersion") // `fetchOpaTests` (in `library.gradle.kts`) downloads these files.

tasks.register<JavaExec>("fuzz") {
    group = "verification"
    description = "Compares rego4k with OPA on generated and mutated cases. Example: -Pseed=1 -Pcount=10000"
    dependsOn(tasks.named("fetchOpaTests"), "classes")
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("rego4k.fuzz.FuzzKt")
    maxHeapSize = "4g"
    jvmArgs("-Xss512m")
    val opa = System.getenv("OPA_BIN") ?: rootProject.file(".bench-tools/opa").absolutePath
    val flags = listOf("seed", "count", "case", "mode", "workers").mapNotNull { p -> findProperty(p)?.let { "--$p=$it" } }
    args(listOf(opa, opaTestsDir.get().asFile.absolutePath, rootProject.layout.buildDirectory.dir("fuzz").get().asFile.absolutePath) + flags)
}
