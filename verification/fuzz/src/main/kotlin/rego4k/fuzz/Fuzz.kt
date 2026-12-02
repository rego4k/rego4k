package rego4k.fuzz

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.fuzz.comparison.Difference
import rego4k.fuzz.comparison.Outcome
import rego4k.fuzz.comparison.differenceOf
import rego4k.fuzz.engines.Engine
import rego4k.fuzz.engines.Opa
import rego4k.fuzz.engines.Rego4kEngine
import rego4k.fuzz.generation.Generator
import rego4k.fuzz.generation.indexes.IndexGenerator
import rego4k.fuzz.generation.builtins.Arguments
import rego4k.fuzz.generation.builtins.BuiltinSignature
import rego4k.fuzz.generation.builtins.capabilities
import rego4k.fuzz.generation.Program
import rego4k.fuzz.generation.shrink
import rego4k.fuzz.generation.transformations
import rego4k.fuzz.suite.suiteCases
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml
import java.io.File
import kotlin.system.exitProcess
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/**
 * Compares rego4k with OPA on many cases (differential testing). See `verification/fuzz/README.md`.
 *
 * Arguments: the opa binary, the directory of the conformance suite, the output directory, and these flags:
 * - `--mode=generate` (default): generated programs and their transformations. `--mode=suite`: the mutated conformance cases.
 *   `--mode=index`: generated programs for the rule index (see [IndexGenerator]).
 * - `--seed=N` (default 1) and `--count=N` (default 1000): the generated programs, or the first N suite cases.
 * - `--case=N`: only the generated program N, to examine one failure again.
 * - `--workers=N`: the number of threads. Each thread has its own OPA engines.
 * - `--slow`: also generate the regex and glob patterns that take exponential time in a backtracking engine.
 * - `--gate=FILE`: the fuzz gate. Run the first [GATE_COUNT] generated programs of seed [GATE_SEED]. Compare the
 *   differences with the known differences in FILE (see [gate]), and do not write the report. `--update` writes FILE again.
 */
fun main(argv: Array<String>) {
    if (!fuzz(argv)) exitProcess(1)
}

/** Runs the fuzzer with the arguments of [main]. Returns false if the fuzz gate fails. */
fun fuzz(argv: Array<String>): Boolean {
    val opa = File(argv[0])
    require(opa.canExecute()) { "$opa is not executable. Run ./gradlew fetchBenchTools, or set OPA_BIN." }
    val out = File(argv[2]).apply { deleteRecursively(); mkdirs() }
    val flags = argv.drop(3).associate { it.removePrefix("--").substringBefore('=') to it.substringAfter('=') }
    val known = flags["gate"]?.let { File(it) }
    val seed = if (known != null) GATE_SEED else flags["seed"]?.toLong() ?: 1
    val count = if (known != null) GATE_COUNT else flags["count"]?.toInt()
    val batches: List<() -> List<Item>> = when (val mode = flags["mode"] ?: "generate") {
        "generate" -> {
            val builtins = capabilities(opa)
            val arguments = Arguments.read(slow = "slow" in flags)
            (flags["case"]?.toInt()?.let { listOf(it) } ?: (0 until (count ?: 1000))).map { i -> { generated(seed, i, builtins, arguments) } }
        }
        "index" -> (flags["case"]?.toInt()?.let { listOf(it) } ?: (0 until (count ?: 1000))).map { i ->
            { IndexGenerator(Random(seed * 1_000_003 + i)).program().let { listOf(Item(it.case("i$seed-$i"), it)) } }
        }
        "suite" -> suiteCases(File(argv[1]), Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml)).let { if (count == null) it else it.take(count) }
            .map { c -> { listOf(Item(c, null)) } }
        else -> throw IllegalArgumentException("unknown mode $mode")
    }
    val tally = Tally()
    val workers = flags["workers"]?.toInt() ?: (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 8)
    inParallel(opa, workers, batches.size) { b, rego4k, oracle ->
        batches[b]().forEach { tally.add(it, rego4k.eval(it.case), oracle.eval(it.case)) }
        if ((b + 1) % 1000 == 0) println("${b + 1} of ${batches.size}: ${tally.line()}")
    }
    println("${batches.size} batches: ${tally.line()}")
    println(tally.profile())
    if (known != null) return gate(tally.differences.values.flatten().associate { (item, d) -> item.case.name to d }, known, "update" in flags)
    report(tally, opa, workers, out)
    return true
}

/**
 * Calls [task] for each index in `0 until n`, on [workers] threads. Each thread has its own engines.
 * The threads have a large stack, because a generated case can nest deeply.
 * If a thread stops with an exception, the run is not complete. Then the function throws, after all threads stop.
 */
private fun inParallel(opa: File, workers: Int, n: Int, task: (Int, Engine, Engine) -> Unit) {
    val next = AtomicInteger()
    val failures = ConcurrentLinkedQueue<Throwable>()
    val threads = (0 until workers).map { w ->
        Thread(null, {
            try {
                Opa(opa).use { oracle ->
                    val rego4k = Rego4kEngine()
                    while (true) task(next.getAndIncrement().takeIf { it < n } ?: break, rego4k, oracle)
                }
            } catch (e: Throwable) {
                failures += e
            }
        }, "fuzz-$w", 512L * 1024 * 1024).apply { start() }
    }
    threads.forEach { it.join() }
    failures.firstOrNull()?.let { throw IllegalStateException("a worker stopped, so the run is not complete", it) }
}

/** One case to run. If the case comes from a generated [Program], the shrinker can make it smaller. */
private data class Item(val case: FuzzCase, val program: Program?) {
    val size get() = case.modules.sumOf { it.length } + case.query.length
}

/** Returns the transformations of the generated program [index]. The seed of the program is ([seed], [index]). */
private fun generated(seed: Long, index: Int, builtins: List<BuiltinSignature>, arguments: Arguments): List<Item> {
    val program = Generator(Random(seed * 1_000_003 + index), builtins, arguments, Random(seed * 1_000_033 + index)).program()
    return transformations.mapNotNull { (name, transform) -> transform(program)?.let { Item(it.case("g$seed-$index/$name"), it) } }
}

/** The counts of a run, and the cases with a difference. */
private class Tally {
    private val cases = AtomicInteger()
    /** The number of cases that OPA could not run, by reason. */
    private val unsupported = ConcurrentHashMap<String, AtomicInteger>()
    /** The outcomes of OPA: the number of cases with solutions, with no solution, and with each error code. */
    private val outcomes = ConcurrentHashMap<String, AtomicInteger>()
    val differences = ConcurrentHashMap<String, ConcurrentLinkedQueue<Pair<Item, Difference>>>()

    fun add(item: Item, rego4k: Outcome, opa: Outcome) {
        cases.incrementAndGet()
        if (opa is Outcome.Unsupported) unsupported.count(opa.reason.substringBefore(':'))
        outcomes.count(when (opa) {
            is Outcome.Solutions -> if (opa.rows.isEmpty()) "no solution" else "solutions"
            is Outcome.Failure -> opa.code
            is Outcome.Unsupported -> "unsupported"
        })
        differenceOf(rego4k, opa)?.let { d -> differences.computeIfAbsent(d.signature) { ConcurrentLinkedQueue() } += item to d }
    }

    private fun ConcurrentHashMap<String, AtomicInteger>.count(key: String) = computeIfAbsent(key) { AtomicInteger() }.incrementAndGet()

    fun line() = "$cases cases, unsupported by OPA: $unsupported, ${differences.values.sumOf { it.size }} differences in ${differences.size} groups"

    /** The share of each outcome of OPA, in percent of the cases. */
    fun profile() = outcomes.entries.sortedByDescending { it.value.get() }.joinToString(", ", "outcomes of OPA: ") { (k, n) -> "$k ${"%.1f".format(100.0 * n.get() / cases.get())}%" }
}

/**
 * Writes one file for each group of differences, `<out>/<N>-<kind>.yaml`, and prints a summary.
 * Before it writes a group, it shrinks the smallest generated cases of the group (at most [SHRUNK] of them).
 */
private fun report(tally: Tally, opa: File, workers: Int, out: File) {
    val groups = tally.differences.entries.map { it.key to it.value.toList() }
        .sortedWith(compareBy({ it.second.first().second.kind }, { -it.second.size }))
    val shrunk = arrayOfNulls<List<Pair<FuzzCase, Difference>>>(groups.size)
    inParallel(opa, workers, groups.size) { n, rego4k, oracle ->
        val (signature, found) = groups[n]
        fun difference(case: FuzzCase) = differenceOf(rego4k.eval(case), oracle.eval(case))
        shrunk[n] = found.sortedBy { (item, _) -> item.size }.mapNotNull { it.first.program?.let { p -> it.first.case.name to p } }.take(SHRUNK)
            .map { (name, program) -> shrink(program) { p -> difference(p.case(""))?.signature == signature }.case("$name/shrunk") }
            .distinctBy { it.copy(name = "") }.mapNotNull { case -> difference(case)?.let { case to it } }
    }
    for ((n, group) in groups.withIndex()) {
        val (signature, found) = group
        val examples = shrunk[n]!! + found.sortedBy { (item, _) -> item.size }.take(EXAMPLES).map { (item, d) -> item.case to d }
        val file = File(out, "${n + 1}-${found.first().second.kind}.yaml")
        file.writeText("# $signature\n# ${found.size} cases\ncases:\n" + examples.joinToString("") { (c, d) -> caseYaml(c, d) })
        println("\n== group ${n + 1}: ${found.size} cases: $signature -> $file")
        println(examples.first().let { (c, d) -> caseYaml(c, d) })
    }
}

/** The number of cases of a group that the report shrinks. */
private const val SHRUNK = 2

/** The number of cases of a group that the report writes without a change. */
private const val EXAMPLES = 20
