package rego4k.fuzz.rounds

import rego4k.fuzz.targets.Case
import rego4k.fuzz.targets.Examiner
import rego4k.fuzz.targets.Target
import rego4k.fuzz.targets.Verdict
import kotlin.random.Random

/** A list of numbers to sort. */
data class Numbers(override val name: String, val numbers: List<Int>) : Case {
    override val size get() = numbers.size
    override val text get() = "numbers: $numbers\n"
}

/**
 * A target with a deliberate bug, to test the fuzzer: [sort] loses a number that occurs two times. An empty list shows
 * nothing, the number 13 makes an exception, and [cases] ends after [count] indexes.
 */
class BuggySort(private val count: Int = Int.MAX_VALUE) : Target<Numbers> {
    override val name = "test/sort"
    override val code = listOf("rego4k.fuzz")
    override val gateCount = 100

    override fun cases(seed: Long, index: Int): List<Numbers> {
        val random = Random(seed * 1_000_003 + index)
        return if (index < count) listOf(Numbers("g$seed-$index", List(random.nextInt(8)) { random.nextInt(14) })) else emptyList()
    }

    override fun examiner() = Examiner<Numbers> { case ->
        val actual = sort(case.numbers)
        when {
            case.numbers.isEmpty() -> Verdict.Skipped("the list is empty")
            actual == case.numbers.sorted() -> Verdict.Holds
            else -> NotSorted(case, actual)
        }
    }

    override fun smaller(case: Numbers) = case.numbers.indices.asSequence().map { i -> case.copy(numbers = case.numbers.filterIndexed { j, _ -> j != i }) }

    private fun sort(numbers: List<Int>): List<Int> = numbers.toSortedSet().toList().also { check(13 !in it) { "unlucky" } }
}

/** The [case] for which the result is [actual]. */
class NotSorted(private val case: Numbers, private val actual: List<Int>) : Verdict.Broken {
    override val kind = "VALUES"
    override val signature = "VALUES"
    override val outcomes = "$actual"
    override val reproduction = "${case.text}actual: $actual\n"
}
