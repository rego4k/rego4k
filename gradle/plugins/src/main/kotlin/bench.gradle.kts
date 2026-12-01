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

/**
 * Downloads the pinned benchmark tools into `.bench-tools/` and examines their checksums.
 * The tools are opa, GraalVM JDK and d3. This task works on Linux and macOS.
 * If `OPA_BIN` or `GRAALVM_HOME` is set, the task makes a symlink to that installation instead.
 */
val fetchBenchTools by tasks.registering {
    group = "benchmark"
    description = "Downloads OPA $opaVersion, GraalVM CE $graalVersion and d3 into .bench-tools/"
    doLast {
        val dir = benchTools.asFile.apply { mkdirs() }
        // If a tool is installed in a different location, for example in the devcontainer image, the task links it.
        // The task does not download that tool.
        fun link(name: String, target: String?) {
            val t = target?.let { File(it) }?.takeIf { it.exists() } ?: return
            val l = File(dir, name).toPath()
            if (Files.isSymbolicLink(l) && Files.readSymbolicLink(l) == t.toPath()) return
            // If the target is this file, for example through a link to `.bench-tools`, a new link would replace the tool
            // with a link to itself.
            if (Files.exists(l) && Files.isSameFile(l, t.toPath())) return
            File(dir, name).deleteRecursively()
            Files.createSymbolicLink(l, t.toPath())
        }
        link("opa", System.getenv("OPA_BIN"))
        link("graalvm", System.getenv("GRAALVM_HOME"))
        val os = if (System.getProperty("os.name").lowercase().contains("mac")) "darwin" else "linux"
        val arm = System.getProperty("os.arch").let { it == "aarch64" || it == "arm64" }
        fun sha256(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
        fun fetch(url: String, to: File, sha: String?) {
            if (to.exists() && (sha == null || sha256(to) == sha)) return
            logger.lifecycle("downloading $url")
            uri(url).toURL().openStream().use { i -> to.outputStream().use { i.copyTo(it) } }
            val want = sha ?: uri("$url.sha256").toURL().readText().trim().split(Regex("\\s+"))[0]
            check(sha256(to) == want) { "checksum mismatch for $url" }
        }
        val opaAsset = "opa_${os}_${if (arm) "arm64" else "amd64"}" + (if (os == "linux") "_static" else "")
        val opa = File(dir, "opa")
        fetch("https://github.com/open-policy-agent/opa/releases/download/$opaVersion/$opaAsset", opa, null)
        opa.setExecutable(true)
        fetch("https://repo1.maven.org/maven2/org/webjars/npm/d3/7.9.2/d3-7.9.2.jar", File(dir, "d3.jar"),
            "8146e1c1eef5f55b4e0ee4e2abe401b57f6be783cedf991cfce39ec9a5337445")
        if (!File(dir, "graalvm/bin/java").exists() && !File(dir, "graalvm/Contents/Home/bin/java").exists()) {
            val graalOs = if (os == "darwin") "macos" else "linux"
            val tgz = File(temporaryDir, "graalvm.tar.gz")
            fetch("https://github.com/graalvm/graalvm-ce-builds/releases/download/graal-$graalVersion/" +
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

// The full benchmark. Each engine runs in its own long-lived worker.
// The workers run interleaved, one chunk at a time (see `Interleave.kt`).
// `-PbenchArgs` goes to the driver (`--passes`, `--chunks`, `--seed`).
// `-PworkerArgs` goes to each worker (`--sampleMs`, `--limit`, warm-up flags).
val hotspotJava = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) }
tasks.register<JavaExec>("bench") {
    group = "benchmark"
    description = "Times native OPA (default and tuned), and rego4k and OPA wasm on GraalVM, interleaved. Then writes the report."
    dependsOn(fetchOpaTests, fetchBenchTools, "classes")
    classpath = runtimeClasspath
    mainClass.set("rego4k.benchmark.timings.InterleaveKt")
    finalizedBy("benchReport")
    doFirst {
        // Do not merge the results from an earlier run into the report of this run.
        listOf("native.json", "native-tuned.json", "jvm.json", "jvm-hotspot.json", "report.html").forEach { benchDir.get().file(it).asFile.delete() }
        val dirs = listOf(opaTestsDir, benchDir).map { it.get().asFile.absolutePath } + benchTools.asFile.absolutePath
        val cp = runtimeClasspath.asPath
        val hs = hotspotJava.get().executablePath.asFile.absolutePath
        val workerArgs = (project.findProperty("workerArgs") as String?)?.split(' ') ?: emptyList()
        fun worker(name: String, java: String, heap: String, main: String, vararg extra: String, jvm: List<String> = emptyList()) =
            listOf("--worker", name, java, "-Xmx$heap", "-Xss512m") + jvm + listOf("-cp", cp, "rego4k.benchmark.$main") + dirs + extra + workerArgs
        args(dirs + ((project.findProperty("benchArgs") as String?)?.split(' ') ?: emptyList()) +
            worker("native", hs, "1g", "NativeBenchKt") +
            worker("native-tuned", hs, "1g", "NativeBenchKt", "--optimize=1", "--gogc=400", "--port=18281", "--out=native-tuned.json") +
            worker("graalvm", graalJava(), "8g", "JvmBenchKt", "--engines=rego4k,wasm", jvm = listOf("-XX:ReservedCodeCacheSize=1g", "-XX:-UseCodeCacheFlushing")) +
            // `-Photspot=true` adds rego4k on the default HotSpot JDK.
            (if (project.hasProperty("hotspot")) worker("hotspot", hs, "3g", "JvmBenchKt", "--engines=rego4k", "--out=jvm-hotspot.json", jvm = listOf("-XX:-UseCodeCacheFlushing")) else emptyList()))
    }
}

// Diagnostic: ./gradlew -q wasmProbe -PbenchArgs="--case=0000"
benchTask("wasmProbe", "rego4k.benchmark.timings.WasmProbeKt", "Times the wasm policy of one case on GraalWasm in detail", graal = true)
