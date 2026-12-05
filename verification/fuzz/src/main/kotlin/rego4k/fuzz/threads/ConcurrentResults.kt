package rego4k.fuzz.threads

import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.caches.RegoCache
import rego4k.encodings.JsonReader
import rego4k.errors.RegoException
import rego4k.fuzz.FuzzCase
import rego4k.fuzz.PolicyCase
import rego4k.fuzz.PolicyTarget
import rego4k.fuzz.caseYaml
import rego4k.fuzz.comparison.Outcome
import rego4k.fuzz.engines.BUDGET
import rego4k.fuzz.engines.BUILTINS
import rego4k.fuzz.engines.outcome
import rego4k.fuzz.generation.Programs
import rego4k.fuzz.targets.Examiner
import rego4k.fuzz.targets.PropertyBreak
import rego4k.fuzz.targets.Verdict
import rego4k.values.Num
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CyclicBarrier

/**
 * One compiled policy on many threads gives the same result as on one thread. The target compiles one policy of a
 * generated program and prepares its query one time. Then [THREADS] threads evaluate the same prepared query at the
 * same time, with the same input and data, and each thread compares its outcome with the single-threaded outcome.
 *
 * At the same time, the threads compile and evaluate small [churn] policies that share the [RegoCache] of the engine.
 * The cache is small, so the threads evict and recompile the policies under contention. Each thread checks that a
 * churn policy gives the value that its module defines, so the cache must never return the policy of another key.
 *
 * Thus the target exercises the evaluator, the trampolines and the LRU cache under contention. The property breaks if a
 * thread gets a different outcome, if a churn policy has the wrong value, or if any thread throws an exception. The
 * generated programs never call a builtin that reads the clock or a random source, so a single-threaded run is
 * deterministic, and a difference is a fault of the concurrency.
 */
class ConcurrentResults(private val programs: Programs) : PolicyTarget {
    override val name = "threads/results"
    override val code = listOf("rego4k.evaluator", "rego4k.caches", "rego4k.caches.lru", "rego4k.values")
    override val gateCount = 60

    override fun cases(seed: Long, index: Int) = listOf(PolicyCase.of("g$seed-$index/threads", programs.program(seed, index)))

    // Each examiner has its own engine with a small cache, so the cases of a worker thread share and churn one cache.
    override fun examiner() = Examiner<PolicyCase> { case -> verdict(case.case) }

    private fun verdict(case: FuzzCase): Verdict {
        val rego = Rego(BUILTINS, cache = RegoCache(maxEntries = CACHE_ENTRIES), budget = BUDGET)
        val input = case.input?.let(JsonReader::parse)
        val data = JsonReader.parse(case.data)
        val prepared = try {
            rego.compile(case.modules.withIndex().associate { (i, m) -> RegoFileName("m$i.rego") to RegoFile(m) }).prepare(case.query)
        } catch (_: RegoException) {
            return Verdict.Skipped("the program does not compile")
        }
        val expected = outcome(prepared, input, data, case.strict)
        if (expected is Outcome.Failure && expected.code == "rego4k_crash") return Verdict.Skipped("the query crashes on one thread")
        if (outcome(prepared, input, data, case.strict) != expected) return Verdict.Skipped("the query is not deterministic")

        val faults = ConcurrentLinkedQueue<String>()
        val barrier = CyclicBarrier(THREADS)
        val threads = List(THREADS) { thread ->
            Thread {
                try {
                    barrier.await()
                    repeat(ITERATIONS) { i ->
                        val actual = outcome(prepared, input, data, case.strict)
                        if (actual != expected) faults += "a thread got $actual, not the single-threaded outcome"
                        val key = (thread * ITERATIONS + i) % CHURN_KEYS
                        val value = rego.compile(churn(key)).eval("data.c.r")
                        if (value != Num(key)) faults += "the cache gave the churn policy of another key: $value, not $key"
                    }
                } catch (e: Throwable) {
                    faults += "a thread threw ${e.javaClass.simpleName}: ${e.message}"
                }
            }.apply { start() }
        }
        threads.forEach { it.join() }
        return faults.firstOrNull()?.let {
            PropertyBreak("THREADS", "THREADS | ${it.substringBefore(':')}", "$THREADS threads, each $ITERATIONS times", "cases:\n" + caseYaml(case, listOf(it)))
        } ?: Verdict.Holds
    }

    private companion object {
        const val THREADS = 4
        const val ITERATIONS = 8

        /** The cache holds fewer policies than the churn uses, so the threads evict and recompile them under contention. */
        const val CACHE_ENTRIES = 4
        const val CHURN_KEYS = 16

        /** A small policy whose rule `data.c.r` has the value [key]. The threads compile and evaluate it to churn the cache. */
        fun churn(key: Int) = mapOf(RegoFileName("c.rego") to RegoFile("package c\n\nr := $key"))
    }
}
