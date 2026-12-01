package rego4k.benchmark.timings

import rego4k.benchmark.*
import rego4k.benchmark.engines.OpaWasm


/**
 * Diagnostic: it shows how fast the wasm policy of one case becomes on GraalWasm, and where the time goes.
 *
 * It compares a new context for each visit (as the benchmark does) with one long-lived context.
 * It times the ABI calls separately from the polyglot memory traffic.
 *
 * Usage: WasmProbe <suite> <benchDir> <tools> --case=NNNN [--seconds=5]
 */
fun main(argv: Array<String>) {
    val args = BenchArgs(argv)
    val c = loadManifest(args.benchDir).first { it.dir.name == args.str("case", "0000") }
    val seconds = args.int("seconds", 5)
    val input = c.inputJson?.toByteArray()
    println("case ${c.id} (${c.note}); input ${input?.size ?: 0} bytes")

    OpaWasm.load(c.wasm, c.dataJson).use { w ->
        for (s in 1..seconds) println("long-lived context, second $s: ${"%.0f".format(timeLoop(1000) { w.eval(input) })} ns/eval")
        println("  of which opa_eval alone (no input write / result read): ${"%.0f".format(timeLoop(1000) { w.evalOnly(input?.size ?: 0) })} ns")
        println("  memory write of input: ${"%.0f".format(timeLoop(1000) { w.writeInputOnly(input) })} ns")
    }
    var sink = 0
    for (v in 1..10) OpaWasm.load(c.wasm, c.dataJson).use { w ->
        timeLoop(20) { sink += w.eval(input).length }
        println("fresh context visit $v: ${"%.0f".format(timeLoop(20) { sink += w.eval(input).length })} ns/eval")
    }
    // Many policies in one engine, as in the benchmark: visit N cases (with a new context for each), for `--rounds` rounds (default 3).
    val many = loadManifest(args.benchDir).filter { it.wasm.exists() }.take(args.int("many", 0))
    if (many.isNotEmpty()) {
        val ok = many.filter { m -> try { OpaWasm.load(m.wasm, m.dataJson).use { true } } catch (e: OpaWasm.UnsupportedPolicy) { false } }
        for (round in 1..args.int("rounds", 3)) {
            val t = ok.map { m -> OpaWasm.load(m.wasm, m.dataJson).use { w -> val i = m.inputJson?.toByteArray(); timeLoop(20) { sink += w.eval(i).length }; timeLoop(20) { sink += w.eval(i).length } } }
            println("round $round over ${ok.size} policies: median ${"%.0f".format(t.sorted()[t.size / 2])} ns/eval")
            codeCache()
        }
        OpaWasm.load(c.wasm, c.dataJson).use { w -> timeLoop(20) { w.eval(input) }; println("case ${c.dir.name} after the others: ${"%.0f".format(timeLoop(20) { w.eval(input) })} ns/eval") }
    }
    // Idle test: run N kept instances until their speed is stable. Then let them stay idle (with GCs), and measure them again.
    val idle = loadManifest(args.benchDir).filter { it.wasm.exists() }.take(args.int("idle", 0))
    if (idle.isNotEmpty()) {
        val kept = idle.mapNotNull { m -> try { OpaWasm.load(m.wasm, m.dataJson) to m.inputJson?.toByteArray() } catch (e: OpaWasm.UnsupportedPolicy) { null } }
        fun round() = kept.map { (w, i) -> timeLoop(20) { sink += w.eval(i).length } }.sorted().let { it[it.size / 2] }
        repeat(args.int("hotRounds", 15)) { r -> println("hot round ${r + 1} over ${kept.size} kept policies: median ${"%.0f".format(round())} ns") }
        codeCache()
        repeat(args.int("idleRounds", 3)) { r ->
            val until = System.nanoTime() + args.int("idleSeconds", 60) * 1_000_000_000L
            var junk = 0L
            while (System.nanoTime() < until) { junk += ByteArray(1 shl 20).size; if (junk % (1L shl 30) == 0L) System.gc() } // allocate memory, so that the GC runs
            System.gc()
            println("after ${args.int("idleSeconds", 60)}s idle (${r + 1}): median ${"%.0f".format(round())} ns")
            codeCache()
        }
    }
    println(sink)
}

private fun codeCache() = java.lang.management.ManagementFactory.getMemoryPoolMXBeans().filter { it.name.contains("CodeHeap") || it.name.contains("Code Cache") }
    .forEach { println("  ${it.name}: ${it.usage.used / 1_048_576} / ${it.usage.max / 1_048_576} MB") }
