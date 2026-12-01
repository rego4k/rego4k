package rego4k.benchmark.timings

import rego4k.benchmark.*
import java.io.File
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.random.Random

/**
 * Runs the engine workers (NativeBench, JvmBench on GraalVM, JvmBench on HotSpot, ...) together.
 * Thus the measurements of all workers occur over the same span of time. The driver does these steps:
 * 1. It divides each pass into chunks.
 * 2. Each worker runs each chunk in turn. For each chunk, the order of the workers is new and random.
 *
 * Thus drift on the host has the same effect on all engines. It does not affect only the engine that runs at that time.
 *
 * Only one worker runs at a time. The other workers wait and do no work. They keep their warm JIT code.
 *
 * Usage: Interleave <suite> <benchDir> <tools> [--passes=10] [--chunks=10] [--seed=1]
 *        --worker <name> <command...> [--worker <name> <command...>]...
 * The driver adds `--serve` to each worker command and starts it. For the protocol, see [drive].
 */
fun main(argv: Array<String>) {
    val split = argv.indexOf("--worker").also { require(it > 0) { "no --worker given" } }
    val args = BenchArgs(argv.copyOfRange(0, split))
    val passes = args.int("passes", 10)
    val chunks = args.int("chunks", 10)
    val rnd = Random(args.int("seed", 1))

    class Worker(val name: String, cmd: List<String>) {
        val log = File(args.benchDir, "worker-$name.log")
        val proc: Process = ProcessBuilder(cmd + "--serve").redirectError(log).start()
        private val out = proc.inputStream.bufferedReader()
        private val inp = proc.outputStream.bufferedWriter()
        /** Waits for [reply]. It ignores all other output. */
        fun await(reply: String) {
            while (true) {
                val line = out.readLine() ?: error("worker $name exited (exit code ${proc.waitFor()}); see $log")
                if (line == reply) return
            }
        }
        fun send(cmd: String) { inp.write(cmd); inp.newLine(); inp.flush() }
    }

    val workers = mutableListOf<Worker>()
    var i = split
    while (i < argv.size) {
        check(argv[i] == "--worker") { "expected --worker at ${argv[i]}" }
        val end = (i + 1 until argv.size).firstOrNull { argv[it] == "--worker" } ?: argv.size
        workers += Worker(argv[i + 1], argv.slice(i + 2 until end))
        i = end
    }
    fun log(msg: String) = println("${LocalTime.now().truncatedTo(ChronoUnit.SECONDS)} $msg")
    // Canary: the driver times a fixed CPU workload before each chunk. If the host becomes slower (power saving,
    // thermal throttling, other load), the canary shows it, independently of the engines. The driver writes it to canary.json.
    val canary = mutableListOf<Pair<Long, Double>>()
    val started = System.currentTimeMillis()
    fun canary() {
        var x = 0L
        val ns = timeLoop(50) { var h = x; for (k in 0 until 10_000) h = h * 31 + k; x = h }
        canary += (System.currentTimeMillis() - started) to ns
        if (x == 42L) println()
    }
    try {
        // Start-up: the JVM workers first validate each case. This step is not timed, thus the workers can do it at the same time.
        for (w in workers) { w.await("ready"); log("${w.name} ready") }
        for (pass in 0..passes) {
            val t0 = System.nanoTime()
            for (chunk in 0 until chunks) for (w in workers.shuffled(rnd)) {
                canary()
                w.send("run $pass $chunk $chunks"); w.await("ok")
            }
            log("pass $pass/$passes done in ${(System.nanoTime() - t0) / 1_000_000_000}s" + if (pass == 0) " (warm-up, not recorded)" else "")
        }
        for (w in workers) { w.send("finish"); check(w.proc.waitFor() == 0) { "worker ${w.name} failed; see ${w.log}" } }
        log("all workers finished")
        File(args.benchDir, "canary.json").writeText("[" + canary.joinToString(",") { (t, ns) -> "[$t,${String.format(java.util.Locale.ROOT, "%.1f", ns)}]" } + "]")
        val cs = canary.drop(canary.size / 10).map { it.second }.sorted() // ignore the first 10%: this is the JIT warm-up of the canary itself
        if (cs.isNotEmpty()) log("canary: median ${"%.0f".format(cs[cs.size / 2])} ns, max/min ${"%.2f".format(cs.last() / cs.first())}")
    } finally {
        workers.forEach { it.proc.destroy() }
    }
}
