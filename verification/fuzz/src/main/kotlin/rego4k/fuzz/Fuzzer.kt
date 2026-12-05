package rego4k.fuzz

import rego4k.fuzz.records.Machine
import rego4k.fuzz.records.Records
import rego4k.fuzz.records.findingKey
import rego4k.fuzz.rounds.Gate
import rego4k.fuzz.rounds.Indexes
import rego4k.fuzz.rounds.Round
import rego4k.fuzz.rounds.command
import rego4k.fuzz.rounds.round
import rego4k.fuzz.rounds.samples
import rego4k.fuzz.targets.Target

/**
 * Examines the [targets] on [workers] threads. It examines one target after the other, so that only one target has
 * servers and processes of OPA at a time.
 */
class Fuzzer(private val targets: List<Target<*>>, private val workers: Int) {
    /** Examines the [indexes] of the [seed] for each target, and adds each round to the [records]. If [print] is true, it prints the reproductions. */
    fun run(seed: Long, indexes: Indexes, records: Records, print: Boolean) {
        for (target in targets) {
            val load = "%.1f".format(Machine.loadAverage())
            val free = Machine.gigabytes(Machine.availableMemory())
            val round = target.round(seed, indexes, workers).also(::print)
            val samples = round.samples(workers)
            records.add(round, samples, load, free)
            samples.forEach { println("  ${it.key}: ${it.count} cases. ${command(it.target, it.seed, it.index)}" + if (print) "\n${it.reproduction}" else "") }
        }
    }

    /**
     * The fuzz gate: the first indexes of its seed, for each target. Returns false if the gate fails. The targets are
     * [complete] if they are all the targets. If [update] is true, it writes the known differences again.
     */
    fun gate(gate: Gate, update: Boolean, complete: Boolean): Boolean {
        val rounds = gateRounds()
        if (update) gate.update(rounds)
        return update || gate.passes(rounds, complete)
    }

    /** The keys of all the differences of the gate. A long run does not report them again. */
    fun keys(): Set<String> = gateRounds().flatMap { it.samples(workers, perGroup = Int.MAX_VALUE) }.map { it.findingKey }.toSet()

    private fun gateRounds() = targets.filter { it.gateCount > 0 }.map { it.round(Gate.SEED, Indexes(count = it.gateCount), workers).also(::print) }

    private fun print(round: Round<*>) = println(
        "${round.target.name}: ${round.examined} cases, ${round.skipped.values.sum()} skipped, ${round.broken.size} broken, ${round.time.inWholeSeconds} s",
    )
}
