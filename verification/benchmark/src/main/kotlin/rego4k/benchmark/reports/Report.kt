package rego4k.benchmark.reports

import rego4k.benchmark.*
import java.io.File
import java.util.zip.ZipFile
import kotlin.math.*
import kotlin.random.Random
import rego4k.values.*

/**
 * Merges native.json, jvm.json and jvm-hotspot.json (if it exists) into build/bench/report.html.
 * The report is one self-contained page (d3 inlined). It compares each engine with native OPA.
 *
 * The statistics compare each engine E with the native baseline. They use the cases that the two engines evaluate correctly.
 *  - The per-case ratio is median(E samples) / median(native samples).
 *  - The suite figure is the geometric mean of the per-case ratios. It has a 95% bootstrap CI (the bootstrap resamples the cases).
 *  - The per-pass figure is the same geometric mean, calculated from the samples of one pass only.
 *    Thus there is one value for each repetition of the suite. It has a 95% t-interval across the passes.
 *  - For each case, a two-sided Mann-Whitney U test (alpha 0.05) puts E into one of three classes:
 *    faster, slower, or no significant difference.
 */
fun main(argv: Array<String>) {
    val args = BenchArgs(argv)
    val dir = File(args.str("dir", args.benchDir.path)) // --dir= reads the results from a different directory (for example, test data)
    fun load(name: String, rename: Map<String, String> = emptyMap()): Obj? =
        File(dir, name).takeIf { it.exists() }?.let { parseJson(it.readText()) as Obj }?.let { o ->
            if (rename.isEmpty()) o else Obj.of("meta" to o["meta"]!!,
                "labels" to Obj((o["labels"] as Obj).entries.map { (k, v) -> Str(rename[(k as Str).value] ?: k.value) to v }),
                "cases" to Arr((o["cases"] as Arr).items.map { c -> c as Obj
                    fun ren(x: Value) = Obj((x as Obj).entries.map { (k, v) -> Str(rename[(k as Str).value] ?: k.value) to v })
                    c.with(Str("status"), ren(c["status"]!!)).with(Str("samples"), ren(c["samples"]!!))
                        .let { x -> c["warmupMs"]?.let { w -> x.with(Str("warmupMs"), ren(w)) } ?: x }
                }))
        }
    val files = listOfNotNull(load("native.json"), load("native-tuned.json", mapOf("native" to "native-tuned")), load("jvm.json"),
        load("jvm-hotspot.json", mapOf("rego4k" to "rego4k-hotspot")))
    require(files.isNotEmpty()) { "no results in $dir" }

    // merge
    val labels = LinkedHashMap<String, String>()
    val meta = LinkedHashMap<String, Value>()
    files.forEach { f -> (f["labels"] as Obj).entries.forEach { (k, v) -> labels[(k as Str).value] = (v as Str).value } }
    files.forEach { f -> (f["labels"] as Obj).entries.forEach { (k, _) -> meta[(k as Str).value] = f["meta"]!! } }
    val order = listOf("native", "rego4k", "wasm", "native-tuned", "wasm-O1", "rego4k-hotspot").filter { it in labels }
    class Case(val id: String, val note: String, val category: String) {
        val status = HashMap<String, String>()
        val samples = HashMap<String, DoubleArray>()
        val warmups = HashMap<String, LongArray>()
    }
    val cases = LinkedHashMap<String, Case>()
    for (f in files) for (c in (f["cases"] as Arr).items) {
        c as Obj
        fun s(k: String) = (c[k] as Str).value
        val case = cases.getOrPut(s("id")) { Case(s("id"), s("note"), s("category")) }
        (c["status"] as Obj).entries.forEach { (k, v) -> case.status[(k as Str).value] = (v as Str).value }
        (c["samples"] as Obj).entries.forEach { (k, v) -> case.samples[(k as Str).value] = (v as Arr).items.map { (it as Num).value.toDouble() }.toDoubleArray() }
        (c["warmupMs"] as? Obj)?.entries?.forEach { (k, v) -> case.warmups[(k as Str).value] = (v as Arr).items.map { (it as Num).value.toLong() }.toLongArray() }
    }
    fun ok(c: Case, e: String) = c.status[e] == "ok" && (c.samples[e]?.size ?: 0) > 0
    val rnd = Random(42)

    fun geomean(xs: DoubleArray) = exp(xs.sumOf { ln(it) } / xs.size)
    fun bootstrapGeomean(xs: DoubleArray, n: Int = 4000): Pair<Double, Double> {
        val logs = xs.map { ln(it) }.toDoubleArray()
        val stats = DoubleArray(n) { var s = 0.0; repeat(logs.size) { s += logs[rnd.nextInt(logs.size)] }; exp(s / logs.size) }
        stats.sort()
        return stats[(0.025 * n).toInt()] to stats[(0.975 * n).toInt() - 1]
    }
    fun median(xs: DoubleArray) = xs.sorted().let { s -> if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2 }

    fun num(d: Double) = Num(java.math.BigDecimal(d).round(java.math.MathContext(6)))
    fun obj(vararg p: Pair<String, Any?>) = Obj(p.mapNotNull { (k, v) -> val vv: Value? = when (v) {
        null -> null; is Value -> v; is Double -> if (v.isFinite()) num(v) else Null; is Int -> Num(v); is String -> Str(v); is Boolean -> Bool(v)
        else -> error("bad $v") }; vv?.let { Str(k) to it } })

    /** Compares engine [e] with [base]. It uses the cases that the two engines get right. */
    fun compare(e: String, base: String): Value? {
        val both = cases.values.filter { ok(it, e) && ok(it, base) }
        if (both.isEmpty()) return null
        val ratios = both.map { median(it.samples[e]!!) / median(it.samples[base]!!) }.toDoubleArray()
        val (lo, hi) = bootstrapGeomean(ratios)
        val passes = minOf(both.minOf { it.samples[e]!!.size }, both.minOf { it.samples[base]!!.size })
        val perPass = DoubleArray(passes) { p -> geomean(both.map { it.samples[e]!![p] / it.samples[base]!![p] }.toDoubleArray()) }
        val (tlo, thi) = tInterval(perPass.map { ln(it) }.toDoubleArray()).let { exp(it.first) to exp(it.second) }
        var faster = 0; var slower = 0; var same = 0
        for (c in both) when (mannWhitney(c.samples[e]!!, c.samples[base]!!)) { -1 -> faster++; 1 -> slower++; else -> same++ }
        val byCat = both.groupBy { it.category }.map { (cat, cs) ->
            val r = cs.map { median(it.samples[e]!!) / median(it.samples[base]!!) }.toDoubleArray()
            val ci = if (r.size >= 3) bootstrapGeomean(r, 2000) else r.min() to r.max()
            obj("category" to cat, "n" to r.size, "geomean" to geomean(r), "lo" to ci.first, "hi" to ci.second)
        }
        return obj("engine" to e, "base" to base, "n" to both.size, "geomean" to geomean(ratios), "lo" to lo, "hi" to hi,
            "perPass" to Arr(perPass.map { num(it) }), "passLo" to tlo, "passHi" to thi,
            "faster" to faster, "slower" to slower, "same" to same,
            "medianRatio" to median(ratios), "byCategory" to Arr(byCat))
    }

    // The core set: the cases that all engines get right
    val core = cases.values.filter { c -> order.all { ok(c, it) } }
    val absolute = order.map { e ->
        val med = core.map { median(it.samples[e]!!) }.toDoubleArray()
        val (lo, hi) = if (med.isNotEmpty()) bootstrapGeomean(med) else Double.NaN to Double.NaN
        val passes = core.minOfOrNull { it.samples[e]!!.size } ?: 0
        obj("engine" to e, "geomeanNs" to (if (med.isEmpty()) Double.NaN else geomean(med)), "lo" to lo, "hi" to hi,
            "perPass" to Arr((0 until passes).map { p -> num(geomean(core.map { it.samples[e]!![p] }.toDoubleArray())) }))
    }
    val coverage = order.map { e ->
        val counts = cases.values.groupingBy { c ->
            val s = c.status[e] ?: "not run"
            when { s == "ok" -> "ok"; s.startsWith("unsupported") -> "unsupported"; s == "mismatch" -> "wrong result"; s == "not run" -> "not run"; else -> "error" }
        }.eachCount()
        obj("engine" to e, "counts" to Obj(counts.map { (k, v) -> Str(k) to Num(v) }))
    }
    // The warm-up time for each case, on its first visit (pass 0) and on later visits
    fun pct(xs: List<Long>, p: Double) = if (xs.isEmpty()) Double.NaN else xs.sorted()[((xs.size - 1) * p).roundToInt()].toDouble()
    val warmup = order.map { e ->
        val timed = cases.values.filter { ok(it, e) }.mapNotNull { it.warmups[e] }
        val first = timed.mapNotNull { it.firstOrNull() }
        val later = timed.flatMap { it.drop(1) }
        obj("engine" to e, "firstMedian" to pct(first, 0.5), "firstP90" to pct(first, 0.9), "firstMax" to pct(first, 1.0),
            "firstTotalS" to first.sum() / 1000.0, "laterMedian" to pct(later, 0.5), "laterP90" to pct(later, 0.9), "cases" to first.size)
    }
    val unsupportedReasons = cases.values.mapNotNull { it.status["wasm"]?.takeIf { s -> s.startsWith("unsupported") } }
        .flatMap { s -> Regex("\"([^\"]+)\":").findAll(s).map { it.groupValues[1] }.toList().ifEmpty { listOf(s.removePrefix("unsupported: ")) } }
        .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(15)
        .map { (k, v) -> obj("builtin" to k, "cases" to v) }

    val rows = cases.values.filter { ok(it, "native") && order.any { e -> e != "native" && ok(it, e) } }.map { c ->
        Obj(listOf(Str("id") to Str(c.id), Str("note") to Str(c.note), Str("category") to Str(c.category)) +
            order.filter { ok(c, it) }.map { e -> Str(e) to num(median(c.samples[e]!!)) })
    }

    val prepare = File(dir, "prepare.json").takeIf { it.exists() }?.let { parseJson(it.readText()) } ?: Obj.EMPTY
    val data = obj(
        "generated" to java.time.ZonedDateTime.now().toString(),
        "engines" to Arr(order.map { obj("key" to it, "label" to labels[it]) }),
        "meta" to Obj(order.map { Str(it) to meta[it]!! }),
        "prepare" to prepare,
        "suiteCases" to cases.size, "coreCases" to core.size,
        "comparisons" to Arr(order.filter { it != "native" }.mapNotNull { compare(it, "native") }),
        // Compare rego4k directly with each of the other forms of OPA
        "headToHeads" to Arr(listOf("wasm", "wasm-O1", "native-tuned").filter { it in order && "rego4k" in order }.mapNotNull { compare("rego4k", it) }),
        "absolute" to Arr(absolute),
        "coverage" to Arr(coverage),
        "canary" to (File(dir, "canary.json").takeIf { it.exists() }?.let { parseJson(it.readText()) } ?: Arr.EMPTY),
        "warmup" to Arr(warmup),
        "wasmUnsupported" to Arr(unsupportedReasons),
        "cases" to Arr(rows),
    )

    // The template is next to this file. Gradle runs the bench in the directory of the bench module.
    val template = File("src/main/kotlin/rego4k/benchmark/reports/report.html").readText()
    val d3 = ZipFile(File(args.toolsDir, "d3.jar")).use { z ->
        val e = z.entries().asSequence().first { it.name.endsWith("/dist/d3.min.js") }
        z.getInputStream(e).readAllBytes().toString(Charsets.UTF_8)
    }
    val html = template.replace("/*__D3__*/", d3.replace("</script", "<\\/script"))
        .replace("/*__DATA__*/null", json(data).replace("</", "<\\/"))
    val out = File(dir, "report.html")
    out.writeText(html)
    println("wrote $out (${out.length() / 1024} KB; ${cases.size} cases, ${core.size} in every engine)")
}

/** The 95% two-sided t-interval for the mean. */
fun tInterval(xs: DoubleArray): Pair<Double, Double> {
    val n = xs.size
    if (n < 2) return xs.firstOrNull().let { (it ?: Double.NaN) to (it ?: Double.NaN) }
    val mean = xs.average()
    val sd = sqrt(xs.sumOf { (it - mean).pow(2) } / (n - 1))
    val t = tCrit(n - 1)
    return (mean - t * sd / sqrt(n.toDouble())) to (mean + t * sd / sqrt(n.toDouble()))
}

private fun tCrit(df: Int): Double {
    val table = doubleArrayOf(12.706, 4.303, 3.182, 2.776, 2.571, 2.447, 2.365, 2.306, 2.262, 2.228, 2.201, 2.179, 2.160, 2.145, 2.131,
        2.120, 2.110, 2.101, 2.093, 2.086, 2.080, 2.074, 2.069, 2.064, 2.060, 2.056, 2.052, 2.048, 2.045, 2.042)
    return if (df <= table.size) table[df - 1] else 1.96
}

/**
 * A two-sided Mann-Whitney U test at alpha 0.05 (normal approximation with tie correction and continuity correction).
 * If [a] is significantly smaller (faster), it returns -1. If [a] is significantly larger (slower), it returns 1.
 * Otherwise, it returns 0.
 */
fun mannWhitney(a: DoubleArray, b: DoubleArray): Int {
    val n1 = a.size; val n2 = b.size
    if (n1 < 3 || n2 < 3) return 0
    val all = (a.map { it to 0 } + b.map { it to 1 }).sortedBy { it.first }
    val ranks = DoubleArray(all.size)
    var i = 0; var tieTerm = 0.0
    while (i < all.size) {
        var j = i
        while (j + 1 < all.size && all[j + 1].first == all[i].first) j++
        val r = (i + j) / 2.0 + 1
        for (k in i..j) ranks[k] = r
        val t = (j - i + 1).toDouble(); tieTerm += t * t * t - t
        i = j + 1
    }
    val r1 = all.indices.filter { all[it].second == 0 }.sumOf { ranks[it] }
    val u1 = r1 - n1 * (n1 + 1) / 2.0
    val mu = n1 * n2 / 2.0
    val n = (n1 + n2).toDouble()
    val sigma = sqrt(n1 * n2 / 12.0 * ((n + 1) - tieTerm / (n * (n - 1))))
    if (sigma == 0.0) return 0
    val z = (abs(u1 - mu) - 0.5) / sigma
    return if (z < 1.96) 0 else if (u1 < mu) -1 else 1
}
