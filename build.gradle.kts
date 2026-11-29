import java.security.MessageDigest
import java.nio.file.Files

plugins {
    kotlin("jvm") version "2.4.21"
    `java-library`
}

group = "rego4k"
version = "0.1.0-SNAPSHOT"

repositories { mavenCentral() }

kotlin { jvmToolchain(21) }

val http4kVersion = "6.61.0.0"

dependencies {
    api("org.http4k:http4k-format-core:$http4kVersion")
    implementation("dev.forkhandles:parser4k:3.2.1.2")
    implementation("org.snakeyaml:snakeyaml-engine:3.0.1")

    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.snakeyaml:snakeyaml-engine:3.0.1")
    testImplementation("org.http4k:http4k-format-jackson:$http4kVersion")
    testImplementation("org.http4k:http4k-format-gson:$http4kVersion")
    testImplementation("org.http4k:http4k-format-moshi:$http4kVersion")
}

// --- OPA conformance suite -------------------------------------------------
val opaVersion: String by project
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
    dependsOn(fetchOpaTests)
    systemProperty("opa.tests.dir", opaTestsDir.get().asFile.absolutePath)
    maxHeapSize = "2g"
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.SHORT }
}

// --- Benchmark: rego4k vs OPA wasm (GraalWasm) vs native OPA ---------------
// Tools (opa binary, GraalVM JDK, d3) live in .bench-tools/; see src/bench/README.md.
val bench: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}
kotlin.target.compilations.getByName("bench").associateWith(kotlin.target.compilations.getByName("main"))
val graalVersion = "25.6.5.1"
dependencies {
    "benchImplementation"("org.snakeyaml:snakeyaml-engine:3.0.1")
    "benchImplementation"("org.graalvm.polyglot:polyglot:$graalVersion")
    "benchImplementation"("org.graalvm.polyglot:wasm:$graalVersion")
}
val benchTools = layout.projectDirectory.dir(".bench-tools")

/**
 * Downloads the pinned, checksummed benchmark tools into .bench-tools/ (opa, GraalVM JDK, d3). linux/macOS.
 * If OPA_BIN or GRAALVM_HOME are set, those installations are symlinked instead.
 */
val fetchBenchTools by tasks.registering {
    group = "benchmark"
    description = "Downloads OPA $opaVersion, GraalVM CE $graalVersion and d3 into .bench-tools/"
    doLast {
        val dir = benchTools.asFile.apply { mkdirs() }
        // Tools installed elsewhere (e.g. baked into the devcontainer image) are linked instead of downloaded.
        fun link(name: String, target: String?) {
            val t = target?.let { File(it) }?.takeIf { it.exists() } ?: return
            val l = File(dir, name).toPath()
            if (Files.isSymbolicLink(l) && Files.readSymbolicLink(l) == t.toPath()) return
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
val benchDir = layout.buildDirectory.dir("bench")
fun graalJava() = listOf("graalvm/bin/java", "graalvm/Contents/Home/bin/java").map { benchTools.file(it).asFile }
    .let { c -> c.firstOrNull { it.exists() } ?: c[0] }.absolutePath
fun benchTask(name: String, main: String, desc: String, graal: Boolean = false, vararg extra: String) =
    tasks.register<JavaExec>(name) {
        group = "benchmark"; description = desc
        dependsOn(fetchOpaTests, fetchBenchTools, "benchClasses")
        classpath = bench.runtimeClasspath
        mainClass.set(main)
        maxHeapSize = "4g"
        jvmArgs("-Xss512m")
        if (graal) executable = graalJava()
        args(opaTestsDir.get().asFile.absolutePath, benchDir.get().asFile.absolutePath, benchTools.asFile.absolutePath, *extra)
        (project.findProperty("benchArgs") as String?)?.let { args(it.split(' ')) }
    }
benchTask("benchPrepare", "rego4k.bench.PrepareKt", "Converts conformance cases to benchmark cases and builds them to wasm")
benchTask("benchJvm", "rego4k.bench.JvmBenchKt", "Times rego4k and OPA wasm (GraalWasm) on the GraalVM JDK", graal = true)
    .configure { jvmArgs("-XX:ReservedCodeCacheSize=1g", "-XX:-UseCodeCacheFlushing") }
benchTask("benchJvmHotspot", "rego4k.bench.JvmBenchKt", "Times rego4k only on the default (HotSpot) JDK", false, "--engines=rego4k", "--out=jvm-hotspot.json")
benchTask("benchNative", "rego4k.bench.NativeBenchKt", "Times native OPA with opa bench")
benchTask("benchReport", "rego4k.bench.ReportKt", "Writes build/bench/report.html")

// The full benchmark: every engine in its own long-lived worker, interleaved chunk by chunk (see Interleave.kt).
// -PbenchArgs goes to the driver (--passes, --chunks, --seed); -PworkerArgs to every worker (--sampleMs, --limit, warm-up flags).
val hotspotJava = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) }
tasks.register<JavaExec>("bench") {
    group = "benchmark"
    description = "Times native OPA (default and tuned), and rego4k and OPA wasm on GraalVM, interleaved; then writes the report"
    dependsOn(fetchOpaTests, fetchBenchTools, "benchClasses")
    classpath = bench.runtimeClasspath
    mainClass.set("rego4k.bench.InterleaveKt")
    finalizedBy("benchReport")
    doFirst {
        // results from an earlier run must not be merged into this one's report
        listOf("native.json", "native-tuned.json", "jvm.json", "jvm-hotspot.json", "report.html").forEach { benchDir.get().file(it).asFile.delete() }
        val dirs = listOf(opaTestsDir, benchDir).map { it.get().asFile.absolutePath } + benchTools.asFile.absolutePath
        val cp = bench.runtimeClasspath.asPath
        val hs = hotspotJava.get().executablePath.asFile.absolutePath
        val workerArgs = (project.findProperty("workerArgs") as String?)?.split(' ') ?: emptyList()
        fun worker(name: String, java: String, heap: String, main: String, vararg extra: String, jvm: List<String> = emptyList()) =
            listOf("--worker", name, java, "-Xmx$heap", "-Xss512m") + jvm + listOf("-cp", cp, "rego4k.bench.$main") + dirs + extra + workerArgs
        args(dirs + ((project.findProperty("benchArgs") as String?)?.split(' ') ?: emptyList()) +
            worker("native", hs, "1g", "NativeBenchKt") +
            worker("native-tuned", hs, "1g", "NativeBenchKt", "--optimize=1", "--gogc=400", "--port=18281", "--out=native-tuned.json") +
            worker("graalvm", graalJava(), "8g", "JvmBenchKt", "--engines=rego4k,wasm", jvm = listOf("-XX:ReservedCodeCacheSize=1g", "-XX:-UseCodeCacheFlushing")) +
            // -Photspot=true adds rego4k on the default HotSpot JDK
            (if (project.hasProperty("hotspot")) worker("hotspot", hs, "3g", "JvmBenchKt", "--engines=rego4k", "--out=jvm-hotspot.json", jvm = listOf("-XX:-UseCodeCacheFlushing")) else emptyList()))
    }
}

// Debug helper: ./gradlew -q opaCase -Pnote='aggregates/count' prints compiled rules and the result of one case.
tasks.register<JavaExec>("opaCase") {
    dependsOn("testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("rego4k.OpaCaseKt")
    args(opaTestsDir.get().asFile.absolutePath, (project.findProperty("note") ?: "").toString())
}

// Debug helper: ./gradlew -q regoEval -Pq='1 + 1' evaluates a query and prints the bindings.
tasks.register<JavaExec>("regoEval") {
    dependsOn("testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("rego4k.RegoEvalKt")
    args((project.findProperty("q") ?: "").toString())
}

// Diagnostic: ./gradlew -q wasmProbe -PbenchArgs="--case=0000"
benchTask("wasmProbe", "rego4k.bench.WasmProbeKt", "Times one case's wasm policy on GraalWasm in detail", graal = true)
