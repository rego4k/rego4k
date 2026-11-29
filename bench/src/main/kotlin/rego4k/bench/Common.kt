package rego4k.bench

import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import rego4k.*
import rego4k.encoding.JsonReader
import rego4k.encoding.JsonWriter
import java.io.File
import java.math.BigDecimal
import java.math.BigInteger

/** The wrapper rule every engine evaluates: the set of the case's query bindings. */
const val ENTRYPOINT = "__bench/__q"
const val QUERY = "data.__bench.__q"

data class BenchCase(
    val id: String,
    val note: String,
    val category: String,
    val dir: File,
    /** Expected value of [QUERY], as a set of binding objects (JSON semantics). */
    val expected: Value,
    val sortBindings: Boolean,
    val hasInput: Boolean,
) {
    fun modules(): Map<String, String> =
        File(dir, "policy").listFiles()!!.sortedBy { it.name }.associate { it.name to it.readText() }
    val dataJson get() = File(dir, "data.json").readText()
    val inputJson get() = File(dir, "input.json").takeIf { it.exists() }?.readText()
    val wasm get() = File(dir, "policy.wasm")
    val wasmO1 get() = File(dir, "policy-O1.wasm")
}

fun json(v: Value): String = JsonWriter.write(v, escapeHtml = false).toString()
fun parseJson(s: String): Value = JsonReader.parse(s)

/** Normalises a result to compare with [BenchCase.expected]: JSON round trip, array bindings optionally sorted. */
fun normalize(v: Value, sortBindings: Boolean): Value {
    fun viaJson(v: Value): Value = when (v) {
        is SetV -> Arr(v.map { viaJson(it) })
        is Arr -> Arr(v.items.map { viaJson(it) })
        is Obj -> Obj(v.entries.map { (k, x) -> Str(if (k is Str) k.value else Rego.toJson(k)) to viaJson(x) })
        else -> v
    }
    val rows = when (v) { is SetV -> v.toList(); is Arr -> v.items; else -> return v }
    return SetV(rows.map { row ->
        val r = viaJson(row)
        if (!sortBindings || r !is Obj) r else Obj(r.entries.map { (k, x) -> k to (if (x is Arr) Arr(x.items.sorted()) else x) })
    }.toSet())
}

fun loadManifest(benchDir: File): List<BenchCase> {
    val m = parseJson(File(benchDir, "cases.json").readText()) as Arr
    return m.items.map { e ->
        e as Obj
        fun s(k: String) = (e[k] as Str).value
        val sort = e["sortBindings"] == Bool.TRUE
        BenchCase(s("id"), s("note"), s("category"), File(benchDir, s("dir")), normalize(e["expected"]!!, sort), sort, e["hasInput"] == Bool.TRUE)
    }
}

@Suppress("UNCHECKED_CAST")
fun loadSuite(root: File): List<Map<String, Any?>> =
    root.listFiles()!!.filter { it.isDirectory }.sortedBy { it.name }.flatMap { dir ->
        dir.walkTopDown().filter { it.isFile && it.name.endsWith(".yaml") }.sortedBy { it.name }.flatMap { f ->
            val doc = Load(LoadSettings.builder().build()).loadFromString(f.readText()) as Map<String, Any?>
            ((doc["cases"] as List<Map<String, Any?>>?) ?: emptyList()).mapIndexed { i, c ->
                c + ("__id" to "${f.parentFile.name}/${f.name}#$i") + ("__category" to dir.name)
            }
        }.toList()
    }

fun yamlToValue(o: Any?): Value = when (o) {
    null -> Null
    is Boolean -> Bool(o)
    is Int -> Num(o)
    is Long -> Num(o)
    is BigInteger -> Num(o)
    is Double -> Num(BigDecimal(o.toString()))
    is Float -> Num(BigDecimal(o.toString()))
    is String -> Str(JsonReader.sanitize(o))
    is List<*> -> Arr(o.map { yamlToValue(it) })
    is Map<*, *> -> Obj(o.map { (k, v) -> Str(k.toString()) to yamlToValue(v) })
    else -> throw IllegalArgumentException("unsupported YAML value ${o.javaClass}")
}

/**
 * The cases a worker times: every `--every`th case (the manifest is ordered by category, so this samples each
 * category in proportion), then the first `--limit`. Every worker must be given the same flags.
 */
fun selectCases(args: BenchArgs): List<BenchCase> {
    val every = args.int("every", 1)
    return loadManifest(args.benchDir).filterIndexed { i, _ -> i % every == 0 }.let { it.take(args.int("limit", it.size)) }
}

/** Command-line flags of the form --name=value after the three fixed path arguments. */
class BenchArgs(args: Array<String>) {
    val suiteDir = File(args[0])
    val benchDir = File(args[1])
    val toolsDir = File(args[2])
    private val flags = args.drop(3).filter { it.startsWith("--") }.associate {
        val kv = it.removePrefix("--").split('=', limit = 2); kv[0] to (kv.getOrNull(1) ?: "true")
    }
    fun str(name: String, default: String) = flags[name] ?: default
    fun int(name: String, default: Int) = flags[name]?.toInt() ?: default
    fun double(name: String, default: Double) = flags[name]?.toDouble() ?: default
}

/** The case order for one pass: a fresh shuffle per pass, reproducible from the seed. */
fun <T> passOrder(items: List<T>, seed: Int, pass: Int): List<T> = items.shuffled(kotlin.random.Random(seed * 7919L + pass))

/** Chunk [chunk] of [chunks] near-equal consecutive slices of [items]. */
fun <T> chunkOf(items: List<T>, chunk: Int, chunks: Int): List<T> =
    items.subList(items.size * chunk / chunks, items.size * (chunk + 1) / chunks)

/**
 * Runs the timing passes. Pass 0 is an unrecorded warm-up; passes 1..N are recorded.
 *
 * Standalone, runs passes 0..`--passes` back to back. With `--serve`, it is a worker for the Interleave
 * driver instead: it prints `ready`, then reads commands from stdin, `run <pass> <chunk> <chunks>` (run that
 * slice of that pass) and `finish`, printing `ok` after each `run`. Returns the number of recorded passes.
 */
fun drive(args: BenchArgs, run: (pass: Int, chunk: Int, chunks: Int) -> Unit): Int {
    if (args.str("serve", "false") == "true") {
        println("ready"); System.out.flush()
        var maxPass = 0
        val input = System.`in`.bufferedReader()
        while (true) {
            val line = input.readLine() ?: break
            val p = line.trim().split(' ')
            when (p[0]) {
                "run" -> { run(p[1].toInt(), p[2].toInt(), p[3].toInt()); maxPass = maxOf(maxPass, p[1].toInt()) }
                "finish" -> return maxPass
                else -> error("unknown command: $line")
            }
            println("ok"); System.out.flush()
        }
        return maxPass
    }
    val passes = args.int("passes", 10)
    for (pass in 0..passes) {
        val t0 = System.nanoTime()
        run(pass, 0, 1)
        System.err.println("pass $pass/$passes done in ${(System.nanoTime() - t0) / 1_000_000_000}s")
    }
    return passes
}

/** How long to warm up before a sample: until the speed stops improving, within limits. */
class Warmup(val windowMs: Int, val stableWindows: Int, val maxMs: Int) {
    companion object {
        /** The unrecorded first pass: strict, so JIT compilations that take a while (e.g. GraalWasm) can finish. */
        fun first(args: BenchArgs) = Warmup(20, args.int("stableWindows0", 10), args.int("maxWarmupMs0", 8000))
        /** Recorded passes: code is normally warm by now, so a short check. */
        fun later(args: BenchArgs) = Warmup(10, args.int("stableWindows", 3), args.int("maxWarmupMs", 2000))
    }

    /**
     * Runs [window] (which measures one window of [windowMs] and returns its mean time per evaluation) until
     * [stableWindows] windows in a row are no more than 3% faster than the best so far, or [maxMs] has
     * passed. Returns the warm-up time in milliseconds.
     */
    inline fun run(window: (ms: Int) -> Double): Long {
        val start = System.nanoTime()
        var best = Double.MAX_VALUE
        var stable = 0
        while (true) {
            val t = window(windowMs)
            if (t < best * 0.97) stable = 0 else stable++
            best = minOf(best, t)
            val elapsed = (System.nanoTime() - start) / 1_000_000
            if (stable >= stableWindows || elapsed >= maxMs) return elapsed
        }
    }
}
