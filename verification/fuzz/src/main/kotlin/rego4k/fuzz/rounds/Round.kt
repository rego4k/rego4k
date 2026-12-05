package rego4k.fuzz.rounds

import rego4k.fuzz.targets.Case
import rego4k.fuzz.targets.Target
import rego4k.fuzz.targets.Verdict
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * The result of one round: the fuzzer examined [examined] cases of the [target], from the [seed]. [skipped] has the number
 * of cases for each reason of [Verdict.Skipped], and [broken] has the cases that break the property.
 */
class Round<C : Case>(
    val target: Target<C>,
    val seed: Long,
    val examined: Int,
    val skipped: Map<String, Int>,
    val broken: List<BrokenCase<C>>,
    val time: Duration,
)

/** A [case] that breaks the property of its target. The target makes it at the [index] of the seed. */
class BrokenCase<C : Case>(val index: Int, val case: C, val verdict: Verdict.Broken)

/**
 * Which indexes of a seed a round examines: the indexes from [first], at most [count] of them, and no new index after the
 * [time]. A round with a time examines more cases on a faster machine, so only a round without a time is deterministic.
 */
data class Indexes(val first: Int = 0, val count: Int = Int.MAX_VALUE, val time: Duration = Duration.INFINITE)

/** Examines the cases of this target at the [indexes] of the [seed], on [workers] threads. */
fun <C : Case> Target<C>.round(seed: Long, indexes: Indexes, workers: Int): Round<C> {
    val start = TimeSource.Monotonic.markNow()
    val examined = AtomicInteger()
    val skipped = ConcurrentHashMap<String, AtomicInteger>()
    val broken = ConcurrentLinkedQueue<BrokenCase<C>>()
    val last = AtomicBoolean()
    val left = generateSequence(indexes.first) { it + 1 }.take(indexes.count).takeWhile { !last.get() && start.elapsedNow() < indexes.time }
    inParallel(this, workers, CASE_LIMIT, left) { index, examination ->
        val cases = cases(seed, index)
        if (cases.isEmpty()) last.set(true)
        for (case in cases) {
            examined.incrementAndGet()
            when (val verdict = examination.examine(case)) {
                is Verdict.Holds -> {}
                is Verdict.Skipped -> skipped.computeIfAbsent(verdict.reason) { AtomicInteger() }.incrementAndGet()
                is Verdict.Broken -> broken += BrokenCase(index, case, verdict)
            }
        }
    }
    return Round(this, seed, examined.get(), skipped.mapValues { it.value.get() }, broken.sortedWith(compareBy({ it.index }, { it.case.name })), start.elapsedNow())
}

/** The time that an examiner gets for one case. A slower case is a fault. It is long, because a loaded machine is slow. */
val CASE_LIMIT = 30.seconds
