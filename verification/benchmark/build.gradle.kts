// The benchmark compares rego4k, OPA wasm (GraalWasm) and native OPA. See `README.md`.
// The tools (opa binary, GraalVM JDK, d3) are in `<root>/.bench-tools/`. The results are in `<root>/build/bench/`.

import rego4k.gradle.bench.FetchBenchTools
import rego4k.gradle.bench.FetchOpa
import rego4k.gradle.bench.GraalJavaExec
import rego4k.gradle.bench.Interleave
import rego4k.gradle.bench.Worker

plugins { id("library") }

val opaVersion = providers.gradleProperty("opaVersion").get()
val graalVersion = libs.versions.graal.get()
val opaTestsDir = layout.buildDirectory.dir("opa-tests/$opaVersion") // `fetchOpaTests` (of the `library` plugin) downloads these files.
val fetchOpaTests = tasks.named("fetchOpaTests")
val benchToolsDir = rootProject.layout.projectDirectory.dir(".bench-tools")
val benchDir = rootProject.layout.buildDirectory.dir("bench")
val runtimeClasspath = sourceSets.main.get().runtimeClasspath

/** The value of the Gradle property [name] (for example `-PbenchArgs="--case=0000 --passes=1"`), divided at each space. */
fun listProperty(name: String) = providers.gradleProperty(name).map { it.split(' ') }.getOrElse(emptyList())

// `-PopaVersion=<tag>` gives a different version, for example the latest release. `OPA_BIN` gives a binary to link to.
val fetchOpa = tasks.register<FetchOpa>("fetchOpa") {
    group = "benchmark"
    description = "Downloads OPA $opaVersion into .bench-tools/opa"
    release.set(opaVersion)
    binary.set(providers.environmentVariable("OPA_BIN"))
    directory.set(benchToolsDir)
}

// The tools are opa (`fetchOpa`), GraalVM JDK and d3. `GRAALVM_HOME` gives a GraalVM JDK to link to.
val fetchBenchTools = tasks.register<FetchBenchTools>("fetchBenchTools") {
    group = "benchmark"
    description = "Downloads OPA $opaVersion, GraalVM CE $graalVersion and d3 into .bench-tools/"
    dependsOn(fetchOpa)
    graalRelease.set(graalVersion)
    graalHome.set(providers.environmentVariable("GRAALVM_HOME"))
    directory.set(benchToolsDir)
}

/** The first arguments of each benchmark program: the conformance suite, the results and the tools. */
val benchDirectories = listOf(opaTestsDir, benchDir).map { it.get().asFile.absolutePath } + benchToolsDir.asFile.absolutePath

fun benchTask(name: String, main: String, desc: String, vararg extra: String) =
    tasks.register<JavaExec>(name) {
        group = "benchmark"; description = desc
        dependsOn(fetchOpaTests, fetchBenchTools)
        classpath = runtimeClasspath
        mainClass.set(main)
        maxHeapSize = "4g"
        jvmArgs("-Xss512m")
        args(benchDirectories + extra + listProperty("benchArgs"))
    }

/** Registers a task that runs [main] on the GraalVM JDK. */
fun graalBenchTask(name: String, main: String, desc: String, vararg jvm: String) =
    tasks.register<GraalJavaExec>(name) {
        group = "benchmark"; description = desc
        dependsOn(fetchOpaTests, fetchBenchTools)
        benchTools.set(benchToolsDir)
        classpath.from(runtimeClasspath)
        mainClass.set(main)
        jvmArgs.set(listOf("-Xmx4g", "-Xss512m", *jvm))
        args(benchDirectories + listProperty("benchArgs"))
    }
benchTask("benchPrepare", "rego4k.benchmark.cases.PrepareKt", "Converts conformance cases to benchmark cases and builds them to wasm")
graalBenchTask("benchJvm", "rego4k.benchmark.timings.JvmBenchKt", "Times rego4k and OPA wasm (GraalWasm) on the GraalVM JDK",
    "-XX:ReservedCodeCacheSize=1g", "-XX:-UseCodeCacheFlushing")
benchTask("benchJvmHotspot", "rego4k.benchmark.timings.JvmBenchKt", "Times rego4k only on the default (HotSpot) JDK", "--engines=rego4k", "--out=jvm-hotspot.json")
benchTask("benchNative", "rego4k.benchmark.timings.NativeBenchKt", "Times native OPA (opa run --server)")
benchTask("benchReport", "rego4k.benchmark.reports.ReportKt", "Writes build/bench/report.html")

benchTask("benchThresholds", "rego4k.benchmark.thresholds.ThresholdCheckKt",
    "Fails if rego4k is slower than verification/benchmark/thresholds.txt permits, in the results of the last run")

// The interleaved benchmarks. Each engine runs in its own long-lived worker.
// The workers run interleaved, one chunk at a time (see `Interleave.kt`).
// `-PbenchArgs` goes to the driver (`--passes`, `--chunks`, `--seed`).
// `-PworkerArgs` goes to each worker (`--sampleMs`, `--every`, `--limit`, warm-up flags).
// These flags come after the flags of the task, so they replace them.
val native = Worker("native", Worker.Jdk.HOTSPOT, "1g", "NativeBenchKt")
val nativeTuned = Worker("native-tuned", Worker.Jdk.HOTSPOT, "1g", "NativeBenchKt", listOf("--optimize=1", "--gogc=400", "--port=18281", "--out=native-tuned.json"))
val graalvm = Worker("graalvm", Worker.Jdk.GRAALVM, "8g", "JvmBenchKt", listOf("--engines=rego4k,wasm"), listOf("-XX:ReservedCodeCacheSize=1g", "-XX:-UseCodeCacheFlushing"))
val rego4kHotspot = Worker("hotspot", Worker.Jdk.HOTSPOT, "3g", "JvmBenchKt", listOf("--engines=rego4k", "--out=jvm-hotspot.json"), listOf("-XX:-UseCodeCacheFlushing"))

/** Registers a task that runs the [workers] interleaved. Then the task writes the report. */
fun interleaved(name: String, description: String, workers: List<Worker>, driverFlags: List<String>, workerFlags: List<String>) =
    tasks.register<Interleave>(name) {
        this.description = description
        dependsOn(fetchOpaTests, fetchBenchTools)
        classpath = runtimeClasspath
        finalizedBy("benchReport")
        results.set(benchDir)
        directories.set(benchDirectories)
        args(benchDirectories + driverFlags + listProperty("benchArgs"))
        this.workers.set(workers)
        hotspotJava.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) }.map { it.executablePath.asFile.absolutePath })
        benchTools.set(benchToolsDir)
        this.workerFlags.set(workerFlags + listProperty("workerArgs"))
    }

// The full benchmark of all engines. `-Photspot=true` adds rego4k on the default HotSpot JDK.
interleaved("bench", "Times native OPA (default and tuned), and rego4k and OPA wasm on GraalVM, interleaved. Then writes the report.",
    listOf(native, nativeTuned, graalvm) + (if (project.hasProperty("hotspot")) listOf(rego4kHotspot) else emptyList()), emptyList(), emptyList())

// The benchmarks with thresholds: native OPA and rego4k on HotSpot only. See "Thresholds" in verification/benchmark/README.md.
// `benchGate` is for each push: every 10th case, in a few minutes. `benchNightly` is for each night: all the cases.
val benchThresholds = tasks.named("benchThresholds")
for (task in listOf(
    interleaved("benchGate", "Times native OPA and rego4k on every 10th case, and compares the ratio with the thresholds",
        listOf(native, rego4kHotspot), listOf("--passes=3", "--chunks=3"), listOf("--every=10")),
    interleaved("benchNightly", "Times native OPA and rego4k on all the cases, and compares the ratio with the thresholds",
        listOf(native, rego4kHotspot), listOf("--passes=3", "--chunks=10"), emptyList()),
)) task.configure { finalizedBy(benchThresholds) }
// The report comes first, so that a run that fails the thresholds also has a report.
benchThresholds.configure { mustRunAfter("benchReport") }

// Diagnostic: ./gradlew -q wasmProbe -PbenchArgs="--case=0000"
graalBenchTask("wasmProbe", "rego4k.benchmark.timings.WasmProbeKt", "Times the wasm policy of one case on GraalWasm in detail")

dependencies {
    implementation(project(":builtins-stdlib-pure"))
    implementation(project(":builtins-stdlib-provided"))
    implementation(project(":builtins-stdlib-impure"))
    implementation(project(":builtins-yaml"))
    implementation(libs.snakeyaml.engine)
    implementation(libs.graal.polyglot)
    implementation(libs.graal.wasm)
}
