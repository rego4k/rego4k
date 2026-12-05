package rego4k.fuzz.rounds

import rego4k.fuzz.targets.Case
import rego4k.fuzz.targets.Fault
import rego4k.fuzz.targets.Target
import rego4k.fuzz.targets.Verdict
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * The smallest case that the fuzzer found for a fault of the [target]: the [reproduction] after the shrinker. The target
 * makes the [case] at the [index] of the [seed]. [count] is the number of cases of the round with the same signature.
 * Two samples with the same [key] probably have the same cause.
 */
data class Sample(val key: String, val target: String, val seed: Long, val index: Int, val case: String, val count: Int, val reproduction: String)

/**
 * The samples of this round, on [workers] threads. The broken cases with the same signature make a group. The fuzzer
 * shrinks the smallest [perGroup] cases of each group, because one signature can have more than one cause. Samples with
 * the same key are one sample.
 */
fun <C : Case> Round<C>.samples(workers: Int, perGroup: Int = PER_GROUP): List<Sample> {
    val samples = ConcurrentLinkedQueue<Sample>()
    val groups = broken.groupBy { it.verdict.signature }.values
    val smallest = groups.flatMap { group -> group.sortedWith(compareBy({ it.case.size }, { it.index })).take(perGroup).map { group.size to it } }
    inParallel(target, workers, CASE_LIMIT, smallest.asSequence()) { (count, broken), examination ->
        val verdict = examination.shrink(target, broken)
        samples += Sample(verdict.key, target.name, seed, broken.index, broken.case.name, count, verdict.reproduction)
    }
    return samples.sortedWith(compareBy({ it.reproduction.length }, { it.index }, { it.case })).distinctBy { it.key }
}

/**
 * The verdict on the smallest case that the shrinker finds. The shrinker takes the first smaller form of the case that
 * has the same signature, until no smaller form has it, or until it examined [SHRINK_LIMIT] cases. It does not shrink a
 * time-out, because each smaller form takes the whole time limit too.
 */
private fun <C : Case> Examination<C>.shrink(target: Target<C>, broken: BrokenCase<C>): Verdict.Broken {
    var case = broken.case
    var verdict = broken.verdict
    var left = if (verdict.kind == Fault.TIMEOUT) 0 else SHRINK_LIMIT
    fun broken(smaller: C): Verdict.Broken? = (examine(smaller) as? Verdict.Broken)?.takeIf { it.signature == verdict.signature }
    while (true) {
        val (smaller, smallerVerdict) = target.smaller(case).takeWhile { left-- > 0 }.firstNotNullOfOrNull { c -> broken(c)?.let { c to it } } ?: return verdict
        case = smaller
        verdict = smallerVerdict
    }
}

/** The number of cases of a group that the fuzzer shrinks. */
private const val PER_GROUP = 4

/** The number of cases that the shrinker examines for one broken case. */
private const val SHRINK_LIMIT = 1000
