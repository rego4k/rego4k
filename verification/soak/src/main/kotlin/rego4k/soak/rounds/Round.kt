package rego4k.soak.rounds

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.fuzz.FuzzCase
import rego4k.fuzz.Item
import rego4k.fuzz.caseYaml
import rego4k.fuzz.comparison.Difference
import rego4k.fuzz.comparison.differenceOf
import rego4k.fuzz.generated
import rego4k.fuzz.generation.builtins.Arguments
import rego4k.fuzz.generation.builtins.capabilities
import rego4k.fuzz.generation.shrink
import rego4k.fuzz.indexed
import rego4k.fuzz.suite.suiteCases
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml
import java.io.File
import java.util.Properties
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

/**
 * One round of fuzzing of the soak run. The run starts each round in a new JVM. Arguments: the opa binary, the
 * directory of the conformance suite, the output directory, and these flags:
 * - `--mode=generate` (default), with `--seed=S` and `--programs=N`: the generated programs 0 to N - 1 of the seed S,
 *   with all their transformations, and N / 5 programs of the rule index.
 * - `--mode=suite`: the mutated cases of the conformance suite.
 * - `--mode=known`, with `--gate=FILE`: the cases of the known differences of the fuzz gate in FILE.
 * - `--workers=N`: the number of threads. Each thread has its own engines.
 *
 * The round compares rego4k with each [Oracle]. It groups the differences by the oracle, the signature and the
 * transformation, shrinks the smallest case of each group, and writes it as a [Sample]. In the mode `known`, each
 * difference is a group of its own. `round.properties` gets the
 * number of cases and of differences.
 */
fun main(argv: Array<String>) {
    val opa = File(argv[0])
    val out = File(argv[2]).apply { deleteRecursively(); mkdirs() }
    val flags = argv.drop(3).associate { it.removePrefix("--").substringBefore('=') to it.substringAfter('=') }
    val builtins = capabilities(opa)
    val mode = flags["mode"] ?: "generate"
    val items: List<Item> = when (mode) {
        "generate" -> {
            val seed = flags.getValue("seed").toLong()
            val programs = flags.getValue("programs").toInt()
            val arguments = Arguments.read(slow = false)
            (0 until programs).flatMap { generated(seed, it, builtins, arguments) } + (0 until programs / 5).map { indexed(seed, it) }
        }
        "suite" -> suiteCases(File(argv[1]), Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml)).map { Item(it, null) }
        "known" -> {
            val arguments = Arguments.read(slow = false)
            File(flags.getValue("gate")).readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.substringBefore('\t') }.map { name ->
                val (seed, index) = GENERATED.matchEntire(name)!!.destructured
                generated(seed.toLong(), index.toInt(), builtins, arguments).single { it.case.name == name }
            }
        }
        else -> throw IllegalArgumentException("unknown mode $mode")
    }
    val workers = flags["workers"]?.toInt() ?: 1
    val found = ConcurrentLinkedQueue<Found>()
    val cases = AtomicInteger()
    inParallel(opa, workers, items) { item, engines ->
        val rego4k = engines.rego4k.eval(item.case)
        for (oracle in Oracle.entries.filter { it.runs(item.case) }) {
            cases.incrementAndGet()
            differenceOf(rego4k, engines.of(oracle).eval(item.case))?.let { found += Found(oracle, item, it) }
        }
    }
    // Each known difference is a group of its own, so that each one gives a key.
    val groups = found.groupBy { listOf(it.oracle, it.difference.signature, transformation(it.item.case)) + if (mode == "known") listOf(it.item.case.name) else emptyList() }
        .values.toList()
    val names = builtins.map { it.name }.toSet()
    val samples = ConcurrentLinkedQueue<Sample>()
    inParallel(opa, workers, groups.withIndex().toList()) { (n, group), engines ->
        val smallest = group.minBy { it.item.size }
        val (case, difference) = shrunk(smallest, engines)
        val key = key(difference, case, names)
        val file = "${n + 1}.yaml"
        File(out, file).writeText("# ${smallest.oracle.label}: $key\n# ${group.size} cases of the round\ncases:\n" + caseYaml(case, difference))
        samples += Sample(key, smallest.oracle.label, transformation(smallest.item.case), smallest.item.case.name, group.size, file)
    }
    Sample.write(out, samples.sortedBy { it.file.removeSuffix(".yaml").toInt() })
    Properties().apply {
        setProperty("cases", cases.get().toString())
        setProperty("differences", found.size.toString())
        File(out, ROUND).writer().use { store(it, null) }
    }
}

/** A difference between rego4k and the [oracle] on the case of the [item]. */
private class Found(val oracle: Oracle, val item: Item, val difference: Difference)

/** The case of [found] after the shrinker, and its difference. A case that does not come from a generated program stays as it is. */
private fun shrunk(found: Found, engines: Engines): Pair<FuzzCase, Difference> {
    val oracle = engines.of(found.oracle)
    fun difference(case: FuzzCase) = differenceOf(engines.rego4k.eval(case), oracle.eval(case))
    val program = found.item.program ?: return found.item.case to found.difference
    val small = shrink(program) { p -> difference(p.case(""))?.signature == found.difference.signature }.case("${found.item.case.name}/shrunk")
    return difference(small)?.let { small to it } ?: (found.item.case to found.difference)
}

/** The transformation of a case: the last part of its name, for example `strict` in `g7-42/strict`. A program of the rule index has none. */
private fun transformation(case: FuzzCase) = case.name.substringAfterLast('/', "index")

/** The name of a generated case, for example `g1-1210/strict`: the seed and the index of the program. */
private val GENERATED = Regex("g(\\d+)-(\\d+)/.+")

/** The file of the counts of a round. */
const val ROUND = "round.properties"
