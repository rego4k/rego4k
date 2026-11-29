package rego4k.bench

import rego4k.*
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/**
 * Times native OPA (the Go binary) over the benchmark cases.
 *
 * `opa bench` can't be used: it always runs Go's 1s benchmark calibration and in practice takes ~25s of wall
 * time per case. Instead each case visit starts `opa run --server` with the case's policy and data, and
 * POSTs the input to `/v1/data/__bench/__q?metrics=true`. The server caches the prepared query, and its
 * `timer_rego_query_eval_ns` metric times evaluation alone, excluding HTTP, input parsing and result
 * encoding, so it is comparable to the JVM harness's prepared-query loop. A sample is the mean of that
 * timer over the requests made in `sampleMs`, after `warmupMs` of warm-up requests.
 *
 * Flags: --passes=10 --warmupMs=20 --sampleMs=20 --workers=4 --limit=N --out=native.json --seed=1
 */
fun main(argv: Array<String>) {
    val args = BenchArgs(argv)
    val passes = args.int("passes", 10)
    val warmupMs = args.int("warmupMs", 20)
    val sampleMs = args.int("sampleMs", 20)
    val workers = args.int("workers", 4)
    val out = File(args.benchDir, args.str("out", "native.json"))
    val rnd = Random(args.int("seed", 1))
    val cases = loadManifest(args.benchDir).let { all -> all.take(args.int("limit", all.size)) }
    val opa = File(args.toolsDir, "opa").absolutePath
    val version = ProcessBuilder(opa, "version").start().inputStream.bufferedReader().readLine().removePrefix("Version: ")
    val gomaxprocs = maxOf(1, Runtime.getRuntime().availableProcessors() / workers)

    val status = ConcurrentHashMap<Pair<String, String>, String>()
    val samples = ConcurrentHashMap<Pair<String, String>, MutableList<Double>>()
    val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
    val ports = ArrayDeque((0 until workers).map { 18181 + it })

    fun visit(c: BenchCase, port: Int, record: Boolean) {
        val key = "native" to c.id
        if (status[key]?.let { it != "ok" } == true) return
        val proc = ProcessBuilder(opa, "run", "--server", "--addr", "127.0.0.1:$port", "--log-level", "error",
            "--disable-telemetry", "--skip-version-check", "policy", "data.json")
            .directory(c.dir).redirectErrorStream(true).redirectOutput(File(c.dir, "opa-server.log"))
            .also { it.environment()["GOMAXPROCS"] = gomaxprocs.toString() }.start()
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
            sample(warmupMs)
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
    for (pass in 0..passes) { // pass 0 validates (and warms the OS caches); it is not recorded
        val t0 = System.nanoTime()
        val pool = Executors.newFixedThreadPool(workers)
        val done = AtomicInteger()
        val freePorts = java.util.concurrent.LinkedBlockingQueue(ports)
        for (c in cases.shuffled(rnd)) pool.execute {
            val port = freePorts.take()
            try { visit(c, port, record = pass > 0) } finally { freePorts.put(port) }
            if (done.incrementAndGet() % 500 == 0) System.err.println("  pass $pass: ${done.get()}/${cases.size}")
        }
        pool.shutdown(); pool.awaitTermination(10, TimeUnit.HOURS)
        if (pass == 0) System.err.println("native: " + cases.groupingBy { status["native" to it.id]!!.substringBefore(':') }.eachCount())
        System.err.println("pass $pass/$passes done in ${(System.nanoTime() - t0) / 1_000_000_000}s")
    }
    System.err.println("timing took ${(System.nanoTime() - started) / 1_000_000_000}s")

    val meta = Obj.of(
        "opa" to Str(version), "workers" to Num(workers), "gomaxprocs" to Num(gomaxprocs),
        "cpus" to Num(Runtime.getRuntime().availableProcessors()),
        "passes" to Num(passes), "warmupMs" to Num(warmupMs), "sampleMs" to Num(sampleMs),
        "method" to Str("opa run --server; mean timer_rego_query_eval_ns per request"),
    )
    writeResults(out, meta, mapOf("native" to "OPA native (Go, v$version)"), cases, status, samples)
    println("wrote $out")
}
