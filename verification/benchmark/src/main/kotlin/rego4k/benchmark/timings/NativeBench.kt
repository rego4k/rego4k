package rego4k.benchmark.timings

import rego4k.benchmark.*
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import rego4k.values.*

/**
 * Times native OPA (the Go binary) over the benchmark cases.
 *
 * The harness cannot use `opa bench`. `opa bench` always runs the 1 s benchmark calibration of Go.
 * In practice, it takes approximately 25 s of wall time for each case.
 *
 * Thus each case visit starts `opa run --server` with the policy and the data of the case.
 * Then it sends the input in a POST request to `/v1/data/__bench/__q?metrics=true`. The server caches the prepared query.
 * Its `timer_rego_query_eval_ns` metric times only the evaluation. The metric does not include HTTP, input parsing or result encoding.
 * Thus the metric is comparable to the prepared-query loop of the JVM harness.
 *
 * First, the harness does a warm-up until the speed stops improving (see [Warmup]).
 * Then it sends requests for `sampleMs`. The sample is the mean of the timer over these requests.
 *
 * Flags: --passes=10 --sampleMs=20 --workers=1 --limit=N --out=native.json --seed=1 --serve, and the [Warmup] flags.
 */
fun main(argv: Array<String>) {
    val args = BenchArgs(argv)
    val warmup0 = Warmup.first(args)
    val warmup = Warmup.later(args)
    val warmups = ConcurrentHashMap<Pair<String, String>, MutableList<Long>>()
    val sampleMs = args.int("sampleMs", 20)
    val workers = args.int("workers", 1)
    val out = File(args.benchDir, args.str("out", "native.json"))
    val seed = args.int("seed", 1)
    val cases = selectCases(args)
    val opa = File(args.toolsDir, "opa").absolutePath
    val version = ProcessBuilder(opa, "version").start().inputStream.bufferedReader().readLine().removePrefix("Version: ")
    val gomaxprocs = maxOf(1, Runtime.getRuntime().availableProcessors() / workers)
    // Tuning flags: --readSpeed (opa run --optimize-store-for-read-speed), --optimize=N (opa build -O=N bundle), --gogc=N
    val readSpeed = args.str("readSpeed", "false") == "true"
    val optimize = args.int("optimize", 0)
    val gogc = args.str("gogc", "").ifBlank { null }

    val status = ConcurrentHashMap<Pair<String, String>, String>()
    val samples = ConcurrentHashMap<Pair<String, String>, MutableList<Double>>()
    val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
    val ports = ArrayDeque((0 until workers).map { args.int("port", 18181) + it })

    fun visit(c: BenchCase, port: Int, record: Boolean) {
        val key = "native" to c.id
        if (status[key]?.let { it != "ok" } == true) return
        // The policy and the data, or an optimised bundle of the two. The harness builds the bundle one time for each case, and does not time it.
        val load = if (optimize > 0) {
            val bundle = File(c.dir, "bundle-O$optimize.tar.gz")
            if (!bundle.exists()) {
                val b = ProcessBuilder(opa, "build", "-O=$optimize", "-e", ENTRYPOINT, "-o", bundle.name, "policy", "data.json")
                    .directory(c.dir).redirectErrorStream(true).start()
                val msg = b.inputStream.bufferedReader().readText()
                if (b.waitFor() != 0) { status[key] = "error: opa build -O=$optimize: ${msg.lineSequence().firstOrNull { it.isNotBlank() }}"; return }
            }
            listOf("--bundle", bundle.name)
        } else listOf("policy", "data.json")
        // A server that another run left on the port would answer the health check, and give the results of its own policy.
        check(portIsFree(port)) { "port $port is in use: stop the process that listens on it (for example an opa server of an earlier run)" }
        val proc = ProcessBuilder(listOf(opa, "run", "--server", "--addr", "127.0.0.1:$port", "--log-level", "error",
            "--disable-telemetry", "--skip-version-check") + (if (readSpeed) listOf("--optimize-store-for-read-speed") else emptyList()) + load)
            .directory(c.dir).redirectErrorStream(true).redirectOutput(File(c.dir, "opa-server.log"))
            .also { pb -> pb.environment()["GOMAXPROCS"] = gomaxprocs.toString(); gogc?.let { pb.environment()["GOGC"] = it } }.start()
        try {
            val base = "http://127.0.0.1:$port"
            val deadline = System.nanoTime() + 20_000_000_000L
            while (true) {
                if (!proc.isAlive) throw IllegalStateException("opa exited: " + File(c.dir, "opa-server.log").readText().take(300))
                val ok = try { http.send(HttpRequest.newBuilder(URI("$base/health")).GET().build(), HttpResponse.BodyHandlers.discarding()).statusCode() == 200 } catch (e: java.io.IOException) { false }
                if (ok) break
                if (System.nanoTime() > deadline) throw IllegalStateException("opa server did not become healthy")
                Thread.sleep(5)
            }
            val body = c.inputJson?.let { "{\"input\":$it}" } ?: "{}"
            val req = HttpRequest.newBuilder(URI("$base/v1/data/__bench/__q?metrics=true")).POST(HttpRequest.BodyPublishers.ofString(body))
                .header("Content-Type", "application/json").build()
            fun call(): Obj {
                val r = http.send(req, HttpResponse.BodyHandlers.ofString())
                if (r.statusCode() != 200) throw IllegalStateException("HTTP ${r.statusCode()}: ${r.body().take(300)}")
                return parseJson(r.body()) as Obj
            }
            fun evalNs(o: Obj) = ((o["metrics"] as Obj)["timer_rego_query_eval_ns"] as Num).value.toDouble()

            if (status[key] == null) {
                val got = normalize(call()["result"] ?: SetV.EMPTY, c.sortBindings)
                status[key] = if (got == c.expected) "ok" else "mismatch"
                if (status[key] != "ok") return
            }
            fun sample(ms: Int): Double {
                val end = System.nanoTime() + ms * 1_000_000L
                var total = 0.0; var n = 0
                while (n < 20 || System.nanoTime() < end) { total += evalNs(call()); n++ }
                return total / n
            }
            warmups.computeIfAbsent(key) { java.util.Collections.synchronizedList(mutableListOf()) } += (if (record) warmup else warmup0).run { ms -> sample(ms) }
            val ns = sample(sampleMs)
            if (record) samples.computeIfAbsent(key) { java.util.Collections.synchronizedList(mutableListOf()) } += ns
        } catch (e: Exception) {
            status[key] = "error: ${e.javaClass.simpleName}: ${e.message?.take(200)}"
            samples.remove(key)
        } finally {
            proc.destroy()
            if (!proc.waitFor(5, TimeUnit.SECONDS)) proc.destroyForcibly().waitFor()
        }
    }

    val started = System.nanoTime()
    val passes = drive(args) { pass, chunk, chunks -> // pass 0 validates the cases and warms the OS caches. The harness does not record it.
        val pool = Executors.newFixedThreadPool(workers)
        val freePorts = java.util.concurrent.LinkedBlockingQueue(ports)
        for (c in chunkOf(passOrder(cases, seed, pass), chunk, chunks)) pool.execute {
            val port = freePorts.take()
            try { visit(c, port, record = pass > 0) } finally { freePorts.put(port) }
        }
        pool.shutdown(); pool.awaitTermination(10, TimeUnit.HOURS)
        if (pass == 0 && chunk == chunks - 1)
            System.err.println("native: " + cases.groupingBy { status["native" to it.id]?.substringBefore(':') ?: "not run" }.eachCount())
    }
    System.err.println("timing took ${(System.nanoTime() - started) / 1_000_000_000}s")

    val meta = Obj.of(
        "opa" to Str(version), "workers" to Num(workers), "gomaxprocs" to Num(gomaxprocs),
        "cpus" to Num(Runtime.getRuntime().availableProcessors()),
        "passes" to Num(passes), "sampleMs" to Num(sampleMs), "every" to Num(args.int("every", 1)),
        "method" to Str("opa run --server; mean timer_rego_query_eval_ns per request"),
        "readSpeed" to Bool(readSpeed), "optimize" to Num(optimize), "gogc" to Str(gogc ?: "default"),
    )
    val tuning = listOfNotNull(if (optimize > 0) "-O=$optimize" else null, gogc?.let { "GOGC=$it" }, if (readSpeed) "read-speed store" else null)
    val label = "OPA native (Go, v$version${if (tuning.isEmpty()) "" else ", " + tuning.joinToString(", ")})"
    writeResults(out, meta, mapOf("native" to label), cases, status, samples, warmups)
    println("wrote $out")
}

/** True if nothing listens on [port] of the loopback address. */
fun portIsFree(port: Int): Boolean =
    try { java.net.ServerSocket(port, 1, java.net.InetAddress.getLoopbackAddress()).close(); true } catch (e: java.io.IOException) { false }
