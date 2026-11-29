package rego4k.bench

import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import rego4k.*
import rego4k.encoding.JsonReader
import rego4k.encoding.JsonWriter
import java.io.File
import java.math.BigDecimal
import java.math.BigInteger

/** The wrapper rule that each engine evaluates. Its value is the set of the query bindings of the case. */
const val ENTRYPOINT = "__bench/__q"
const val QUERY = "data.__bench.__q"

data class BenchCase(
    val id: String,
    val note: String,
    val category: String,
    val dir: File,
    /** The expected value of [QUERY], as a set of binding objects (JSON semantics). */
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

/**
 * Normalises a result, to compare it with [BenchCase.expected].
 * The function converts the result to JSON values and back. If [sortBindings] is true, it sorts array bindings.
 */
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
 * Returns the cases that a worker times.
 *
 * The function selects each `--every`th case. The manifest is in the order of the categories, thus each category
 * gets a proportional number of cases. Then the function keeps the first `--limit` cases.
 * Give the same flags to all workers.
 */
fun selectCases(args: BenchArgs): List<BenchCase> {
    val every = args.int("every", 1)
    return loadManifest(args.benchDir).filterIndexed { i, _ -> i % every == 0 }.let { it.take(args.int("limit", it.size)) }
}

/** Command-line flags of the form --name=value. They come after the three fixed path arguments. */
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

/** The order of the cases for one pass. Each pass gets a new random order. The same seed gives the same order. */
fun <T> passOrder(items: List<T>, seed: Int, pass: Int): List<T> = items.shuffled(kotlin.random.Random(seed * 7919L + pass))

/** Divides [items] into [chunks] consecutive chunks of almost equal size. Returns the chunk with the index [chunk]. */
fun <T> chunkOf(items: List<T>, chunk: Int, chunks: Int): List<T> =
    items.subList(items.size * chunk / chunks, items.size * (chunk + 1) / chunks)

/**
 * Runs the timed passes. Pass 0 is a warm-up pass, and the function does not record it. The function records passes 1..N.
 *
 * Without `--serve`, the function runs passes 0..`--passes` one after the other.
 * With `--serve`, the function is a worker for the Interleave driver. It does these steps:
 * 1. It prints `ready`.
 * 2. It reads commands from stdin. The command `run <pass> <chunk> <chunks>` runs that chunk of that pass.
 *    The command `finish` stops the worker.
 * 3. After each `run`, it prints `ok`.
 *
 * Returns the number of recorded passes.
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

/** The warm-up before a sample. The warm-up continues until the speed stops improving, within limits. */
class Warmup(val windowMs: Int, val stableWindows: Int, val maxMs: Int) {
    companion object {
        /**
         * The warm-up for the first pass. The benchmark does not record this pass.
         * The warm-up is strict, so that slow JIT compilations (for example, GraalWasm) can finish.
         */
        fun first(args: BenchArgs) = Warmup(20, args.int("stableWindows0", 10), args.int("maxWarmupMs0", 8000))
        /** The warm-up for the recorded passes. Usually the code is already warm, so the check is short. */
        fun later(args: BenchArgs) = Warmup(10, args.int("stableWindows", 3), args.int("maxWarmupMs", 2000))
    }

    /**
     * Runs [window] again and again. [window] measures one window of [windowMs] and returns its mean time per evaluation.
     * The function stops when [stableWindows] consecutive windows are not more than 3% faster than the best window.
     * It also stops when [maxMs] has passed. Returns the warm-up time in milliseconds.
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
