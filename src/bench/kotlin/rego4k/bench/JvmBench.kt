package rego4k.bench

import rego4k.*
import java.io.File
import kotlin.random.Random

/**
 * Times rego4k and OPA-wasm-on-GraalWasm over the benchmark cases.
 *
 * Every case is first validated against the suite's expected result; only cases an engine gets right are
 * timed for it. Then the whole suite is run [passes] times, in a fresh random order each pass. For each
 * visit an engine is set up (compile / instantiate, untimed), warmed until its speed stops improving (see [Warmup]), then run in a loop for
 * `sampleMs`; the sample is the mean time per evaluation. A pass therefore gives one sample per case and
 * engine, and the passes give the repeated measurements the report's confidence intervals come from.
 * Under the Interleave driver (`--serve`) the passes arrive in chunks, alternating with the other engines.
 *
 * Flags: --engines=rego4k,wasm,wasm-O1 --passes=10 --sampleMs=20 --limit=N --out=jvm.json --seed=1 --serve
 *        --stableWindows0=10 --maxWarmupMs0=8000 --stableWindows=3 --maxWarmupMs=2000 (see [Warmup])
 */
fun main(argv: Array<String>) {
    val args = BenchArgs(argv)
    val engines = args.str("engines", "rego4k,wasm").split(',')
    val warmup0 = Warmup.first(args)
    val warmup = Warmup.later(args)
    val sampleMs = args.int("sampleMs", 20)
    val out = File(args.benchDir, args.str("out", "jvm.json"))
    val rnd = Random(args.int("seed", 1))
    val cases = selectCases(args)

    val runners = engines.associateWith { name ->
        when (name) {
            "rego4k" -> Rego4kRunner()
            "wasm" -> WasmRunner(optimized = false)
            "wasm-O1" -> WasmRunner(optimized = true)
            else -> error("unknown engine $name")
        }
    }

    // --- validation
    val status = HashMap<Pair<String, String>, String>() // (engine, case id) -> ok | reason
    for ((i, c) in cases.withIndex()) {
        for ((name, r) in runners) status[name to c.id] = try {
            r.open(c).use { inst ->
                val got = normalize(inst.result(), c.sortBindings)
                if (got == c.expected) "ok" else "mismatch"
            }
        } catch (e: OpaWasm.UnsupportedPolicy) { "unsupported: ${e.message}" }
        catch (e: StackOverflowError) { "error: stack overflow" }
        catch (e: Exception) { "error: ${e.javaClass.simpleName}: ${e.message?.take(200)}" }
        if (i % 200 == 0) System.err.println("validated ${i + 1}/${cases.size}")
    }
    for (name in engines) System.err.println("$name: " + cases.groupingBy { status[name to it.id]!!.substringBefore(':') }.eachCount())

    // --- timing
    val samples = HashMap<Pair<String, String>, MutableList<Double>>()
    val warmups = HashMap<Pair<String, String>, MutableList<Long>>() // warm-up ms per pass, including pass 0
    val runnable = cases.filter { c -> engines.any { status[it to c.id] == "ok" } }
    var sink = 0
    fun visit(c: BenchCase, name: String, record: Boolean) {
        if (status[name to c.id] != "ok") return
        try {
            runners[name]!!.open(c).use { inst ->
                val warmMs = (if (record) warmup else warmup0).run { ms -> timeLoop(ms) { sink += inst.eval() } }
                val ns = timeLoop(sampleMs) { sink += inst.eval() }
                warmups.getOrPut(name to c.id) { mutableListOf() } += warmMs
                if (record) samples.getOrPut(name to c.id) { mutableListOf() } += ns
            }
        } catch (e: Throwable) {
            status[name to c.id] = "error during timing: ${e.javaClass.simpleName}: ${e.message?.take(200)}"
            samples.remove(name to c.id)
        }
    }
    val seed = args.int("seed", 1)
    val started = System.nanoTime()
    val passes = drive(args) { pass, chunk, chunks -> // pass 0 warms the JIT and is not recorded
        for (c in chunkOf(passOrder(runnable, seed, pass), chunk, chunks)) for (name in engines.shuffled(rnd)) visit(c, name, record = pass > 0)
    }
    System.err.println("timing took ${(System.nanoTime() - started) / 1_000_000_000}s (sink $sink)")

    val rt = Runtime.getRuntime()
    val meta = Obj.of(
        "jvm" to Str("${System.getProperty("java.vm.name")} ${System.getProperty("java.runtime.version")}"),
        "os" to Str("${System.getProperty("os.name")} ${System.getProperty("os.arch")}"),
        "cpus" to Num(rt.availableProcessors()), "maxHeapMb" to Num(rt.maxMemory() / 1_048_576),
        "passes" to Num(passes), "sampleMs" to Num(sampleMs), "every" to Num(args.int("every", 1)),
        "warmup" to Str("until 3 windows of 10 ms improve <3% (first pass: 10 windows of 20 ms, max 8 s)"),
        "codeCacheMb" to Num(java.lang.management.ManagementFactory.getMemoryPoolMXBeans().filter { it.name.startsWith("CodeHeap") }.sumOf { it.usage.used } / 1_048_576),
        "engines" to Arr(engines.map { Str(runners[it]!!.label) }),
    )
    writeResults(out, meta, engines.associateWith { runners[it]!!.label }, cases, status, samples, warmups)
    println("wrote $out")
}

/** Runs [op] repeatedly for at least [ms] milliseconds (and at least once); returns mean nanoseconds per call. */
inline fun timeLoop(ms: Int, op: () -> Unit): Double {
    val start = System.nanoTime()
    val deadline = start + ms * 1_000_000L
    var n = 0L
    var now: Long
    do { op(); n++; now = System.nanoTime() } while (now < deadline)
    return (now - start).toDouble() / n
}

interface Instance : AutoCloseable {
    /** The value of [QUERY], for validation. */
    fun result(): Value
    /** One timed evaluation; returns something cheap derived from the result so it can't be optimised away. */
    fun eval(): Int
    override fun close() {}
}

interface Runner { val label: String; fun open(c: BenchCase): Instance }

class Rego4kRunner : Runner {
    override val label = "rego4k (${System.getProperty("java.vm.name")} ${System.getProperty("java.specification.version")})"
    private val engine = RegoEngine()
    override fun open(c: BenchCase): Instance {
        val prepared = engine.compile(c.modules()).prepare("__r = $QUERY")
        val data = parseJson(c.dataJson)
        val input = c.inputJson?.let { parseJson(it) }
        return object : Instance {
            override fun result() = prepared.eval(input, data).firstOrNull()?.get("__r") ?: SetV.EMPTY
            override fun eval() = prepared.eval(input, data).size
        }
    }
}

/** OPA's wasm build of the case; [optimized] uses the `opa build -O=1` one. */
class WasmRunner(private val optimized: Boolean) : Runner {
    override val label = "OPA wasm${if (optimized) " -O=1" else ""} (GraalWasm ${org.graalvm.polyglot.Engine.create().use { it.version }})"
    override fun open(c: BenchCase): Instance {
        val file = if (optimized) c.wasmO1 else c.wasm
        if (!file.exists()) throw OpaWasm.UnsupportedPolicy("opa build failed")
        val w = OpaWasm.load(file, c.dataJson)
        val input = c.inputJson?.toByteArray()
        return object : Instance {
            override fun result(): Value {
                val rs = parseJson(w.eval(input)) as Arr
                return ((rs.items.firstOrNull() as? Obj)?.get(Str("result"))) ?: SetV.EMPTY
            }
            override fun eval() = w.eval(input).length
            override fun close() = w.close()
        }
    }
}

/** Shared results format: per case, each engine's validation status and per-pass samples (ns/op). */
fun writeResults(out: File, meta: Value, labels: Map<String, String>, cases: List<BenchCase>, status: Map<Pair<String, String>, String>,
                 samples: Map<Pair<String, String>, List<Double>>, warmups: Map<Pair<String, String>, List<Long>>) {
    val rows = cases.map { c ->
        Obj.of(
            "id" to Str(c.id), "note" to Str(c.note), "category" to Str(c.category),
            "status" to Obj(labels.keys.mapNotNull { e -> status[e to c.id]?.let { Str(e) to Str(it) } }),
            "samples" to Obj(labels.keys.mapNotNull { e -> samples[e to c.id]?.let { s -> Str(e) to Arr(s.map { Num(java.math.BigDecimal(it).setScale(1, java.math.RoundingMode.HALF_UP)) }) } }),
            "warmupMs" to Obj(labels.keys.mapNotNull { e -> warmups[e to c.id]?.let { w -> Str(e) to Arr(w.map { Num(it) }) } }),
        )
    }
    out.parentFile.mkdirs()
    out.writeText(json(Obj.of("meta" to meta, "labels" to Obj(labels.map { (k, v) -> Str(k) to Str(v) }), "cases" to Arr(rows))))
}
