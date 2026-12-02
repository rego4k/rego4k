// The benchmark module. It compares rego4k, OPA wasm (GraalWasm) and native OPA. See `bench/README.md`.
// The tools (opa binary, GraalVM JDK, d3) are in `<root>/.bench-tools/`. The results are in `<root>/build/bench/`.

import java.nio.file.Files
import java.security.MessageDigest

plugins { id("library") }

val opaVersion = providers.gradleProperty("opaVersion").get()
val graalVersion = versionCatalogs.named("libs").findVersion("graal").get().requiredVersion
val opaTestsDir = layout.buildDirectory.dir("opa-tests/$opaVersion") // `fetchOpaTests` (in `library.gradle.kts`) downloads these files.
val fetchOpaTests = tasks.named("fetchOpaTests")
val benchTools = rootProject.layout.projectDirectory.dir(".bench-tools")
val benchDir = rootProject.layout.buildDirectory.dir("bench")
val runtimeClasspath = sourceSets.main.get().runtimeClasspath

val os = if (System.getProperty("os.name").lowercase().contains("mac")) "darwin" else "linux"
val arm = System.getProperty("os.arch").let { it == "aarch64" || it == "arm64" }

fun sha256(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }

/**
 * Downloads [url] to [to], unless [to] exists and its checksum is [sha]. If [sha] is null, the published checksum in
 * `<url>.sha256` gives the expected value.
 */
fun download(url: String, to: File, sha: String?) {
    if (to.exists() && (sha == null || sha256(to) == sha)) return
    logger.lifecycle("downloading $url")
    uri(url).toURL().openStream().use { i -> to.outputStream().use { i.copyTo(it) } }
    val want = sha ?: uri("$url.sha256").toURL().readText().trim().split(Regex("\\s+"))[0]
    check(sha256(to) == want) { "checksum mismatch for $url" }
}

/**
 * Makes the symlink `.bench-tools/<name>` to [target], if [target] is set and exists. Thus the tasks use a tool that
 * is installed in a different location, for example in the devcontainer image, and do not download it.
 */
fun link(name: String, target: String?) {
    val t = target?.let { File(it) }?.takeIf { it.exists() } ?: return
    val l = benchTools.file(name).asFile.toPath()
    if (Files.isSymbolicLink(l) && Files.readSymbolicLink(l) == t.toPath()) return
    // If the target is this file, for example through a link to `.bench-tools`, a new link would replace the tool
    // with a link to itself.
    if (Files.exists(l) && Files.isSameFile(l, t.toPath())) return
    l.toFile().deleteRecursively()
    Files.createSymbolicLink(l, t.toPath())
}

/** Returns true if `opa version` of [opa] gives the version [opaVersion]. */
fun hasOpaVersion(opa: File): Boolean {
    val process = ProcessBuilder(opa.absolutePath, "version").redirectErrorStream(true).start()
    val text = process.inputStream.bufferedReader().readText()
    return process.waitFor() == 0 && text.lines().contains("Version: ${opaVersion.removePrefix("v")}")
}

/**
 * Downloads the opa binary of [opaVersion] into `.bench-tools/opa`, and examines its published checksum.
 * `-PopaVersion=<tag>` gives a different version, for example the latest release. If `OPA_BIN` is set, the task makes
 * a symlink to that binary instead. The task does not write over a symlink, because its target is not in `.bench-tools`.
 */
val fetchOpa = tasks.register("fetchOpa") {
    group = "benchmark"
    description = "Downloads OPA $opaVersion into .bench-tools/opa"
    doLast {
        benchTools.asFile.mkdirs()
        link("opa", System.getenv("OPA_BIN"))
        val opa = benchTools.file("opa").asFile
        if (Files.isSymbolicLink(opa.toPath()) || opa.exists() && hasOpaVersion(opa)) return@doLast
        opa.delete()
        val asset = "opa_${os}_${if (arm) "arm64" else "amd64"}" + (if (os == "linux") "_static" else "")
        download("https://github.com/open-policy-agent/opa/releases/download/$opaVersion/$asset", opa, null)
        opa.setExecutable(true)
    }
}

/**
 * Downloads the pinned benchmark tools into `.bench-tools/` and examines their checksums.
 * The tools are opa (`fetchOpa`), GraalVM JDK and d3. This task works on Linux and macOS.
 * If `GRAALVM_HOME` is set, the task makes a symlink to that installation instead.
 */
val fetchBenchTools = tasks.register("fetchBenchTools") {
    group = "benchmark"
    description = "Downloads OPA $opaVersion, GraalVM CE $graalVersion and d3 into .bench-tools/"
    dependsOn(fetchOpa)
    doLast {
        val dir = benchTools.asFile
        link("graalvm", System.getenv("GRAALVM_HOME"))
        download("https://repo1.maven.org/maven2/org/webjars/npm/d3/7.9.2/d3-7.9.2.jar", File(dir, "d3.jar"),
            "8146e1c1eef5f55b4e0ee4e2abe401b57f6be783cedf991cfce39ec9a5337445")
        if (!File(dir, "graalvm/bin/java").exists() && !File(dir, "graalvm/Contents/Home/bin/java").exists()) {
            val graalOs = if (os == "darwin") "macos" else "linux"
            val tgz = File(temporaryDir, "graalvm.tar.gz")
            download("https://github.com/graalvm/graalvm-ce-builds/releases/download/graal-$graalVersion/" +
                "graalvm-community-jdk-25i6-25.0.5.1_${graalOs}-${if (arm) "aarch64" else "x64"}_bin.tar.gz", tgz, null)
            val g = File(dir, "graalvm").apply { mkdirs() }
            check(ProcessBuilder("tar", "-xzf", tgz.absolutePath, "-C", g.absolutePath, "--strip-components=1").inheritIO().start().waitFor() == 0)
            tgz.delete()
        }
    }
}
fun graalJava() = listOf("graalvm/bin/java", "graalvm/Contents/Home/bin/java").map { benchTools.file(it).asFile }
    .let { c -> c.firstOrNull { it.exists() } ?: c[0] }.absolutePath
fun benchTask(name: String, main: String, desc: String, graal: Boolean = false, vararg extra: String) =
    tasks.register<JavaExec>(name) {
        group = "benchmark"; description = desc
        dependsOn(fetchOpaTests, fetchBenchTools, "classes")
        classpath = runtimeClasspath
        mainClass.set(main)
        maxHeapSize = "4g"
        jvmArgs("-Xss512m")
        if (graal) setExecutable(graalJava())
        args(opaTestsDir.get().asFile.absolutePath, benchDir.get().asFile.absolutePath, benchTools.asFile.absolutePath, *extra)
        (project.findProperty("benchArgs") as String?)?.let { args(it.split(' ')) }
    }
benchTask("benchPrepare", "rego4k.benchmark.cases.PrepareKt", "Converts conformance cases to benchmark cases and builds them to wasm")
benchTask("benchJvm", "rego4k.benchmark.timings.JvmBenchKt", "Times rego4k and OPA wasm (GraalWasm) on the GraalVM JDK", graal = true)
    .configure { jvmArgs("-XX:ReservedCodeCacheSize=1g", "-XX:-UseCodeCacheFlushing") }
benchTask("benchJvmHotspot", "rego4k.benchmark.timings.JvmBenchKt", "Times rego4k only on the default (HotSpot) JDK", false, "--engines=rego4k", "--out=jvm-hotspot.json")
benchTask("benchNative", "rego4k.benchmark.timings.NativeBenchKt", "Times native OPA (opa run --server)")
benchTask("benchReport", "rego4k.benchmark.reports.ReportKt", "Writes build/bench/report.html")

benchTask("benchThresholds", "rego4k.benchmark.thresholds.ThresholdCheckKt",
    "Fails if rego4k is slower than verification/benchmark/thresholds.txt permits, in the results of the last run")

// The interleaved benchmarks. Each engine runs in its own long-lived worker.
// The workers run interleaved, one chunk at a time (see `Interleave.kt`).
// `-PbenchArgs` goes to the driver (`--passes`, `--chunks`, `--seed`).
// `-PworkerArgs` goes to each worker (`--sampleMs`, `--every`, `--limit`, warm-up flags).
// These flags come after the flags of the task, so they replace them.
val hotspotJava = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) }
fun hotspot() = hotspotJava.get().executablePath.asFile.absolutePath

/** A worker of the Interleave driver: a JVM that runs [main] with [flags]. */
class Worker(val name: String, val java: () -> String, val heap: String, val main: String, val flags: List<String> = emptyList(), val jvm: List<String> = emptyList())
val native = Worker("native", ::hotspot, "1g", "NativeBenchKt")
val nativeTuned = Worker("native-tuned", ::hotspot, "1g", "NativeBenchKt", listOf("--optimize=1", "--gogc=400", "--port=18281", "--out=native-tuned.json"))
val graalvm = Worker("graalvm", ::graalJava, "8g", "JvmBenchKt", listOf("--engines=rego4k,wasm"), listOf("-XX:ReservedCodeCacheSize=1g", "-XX:-UseCodeCacheFlushing"))
val rego4kHotspot = Worker("hotspot", ::hotspot, "3g", "JvmBenchKt", listOf("--engines=rego4k", "--out=jvm-hotspot.json"), listOf("-XX:-UseCodeCacheFlushing"))

/** Registers a task that runs the [workers] interleaved. Then the task writes the report. */
fun interleaved(name: String, description: String, workers: List<Worker>, driverFlags: List<String>, workerFlags: List<String>) =
    tasks.register<JavaExec>(name) {
        group = "benchmark"
        this.description = description
        dependsOn(fetchOpaTests, fetchBenchTools, "classes")
        classpath = runtimeClasspath
        mainClass.set("rego4k.benchmark.timings.InterleaveKt")
        finalizedBy("benchReport")
        doFirst {
            // Do not merge the results from an earlier run into the report of this run.
            listOf("native.json", "native-tuned.json", "jvm.json", "jvm-hotspot.json", "report.html").forEach { benchDir.get().file(it).asFile.delete() }
            val dirs = listOf(opaTestsDir, benchDir).map { it.get().asFile.absolutePath } + benchTools.asFile.absolutePath
            fun property(name: String) = (project.findProperty(name) as String?)?.split(' ') ?: emptyList()
            args(dirs + driverFlags + property("benchArgs") + workers.flatMap { w ->
                listOf("--worker", w.name, w.java(), "-Xmx${w.heap}", "-Xss512m") + w.jvm +
                    listOf("-cp", runtimeClasspath.asPath, "rego4k.benchmark.timings.${w.main}") + dirs + w.flags + workerFlags + property("workerArgs")
            })
        }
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
benchTask("wasmProbe", "rego4k.benchmark.timings.WasmProbeKt", "Times the wasm policy of one case on GraalWasm in detail", graal = true)
