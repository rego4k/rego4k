package rego4k.debugger.replays

import rego4k.Rego
import rego4k.builtins.BuiltinException
import rego4k.builtins.contexts.ImpureCalls
import rego4k.builtins.contexts.ZoneData
import rego4k.errors.RegoException
import rego4k.evaluator.tracers.Op
import rego4k.evaluator.tracers.TraceEvent
import rego4k.sources.ValueSource
import rego4k.sources.reads.Read
import rego4k.values.Value
import java.time.Instant
import java.time.ZoneId

/**
 * The values that make each replay of a query give the same steps:
 * - The provided values: the [time] of the query, the [localZone] and the [runtime] of `Rego`, and the version of the
 *   time zone data ([zoneData]). A replay gives the first three again. The time zone data comes from the JVM, so a
 *   replay on a JVM with another version can differ (see [ZoneData]).
 * - The [calls] of the impure builtins, in the order of the calls. A replay gives their results again, and does not
 *   call the builtins (see [impureCalls]).
 * - The [lastSolution]: the step of the `Exit` of the query for its last solution, or null if the query has no
 *   solution. After it, the evaluation only searches for more solutions, so a replay does not pause there.
 *
 * [record] evaluates the query one time to the end, with a tracer that counts the steps, and records the calls. Thus each call has the
 * memo and the cache of one query, as in OPA: two calls of `rand.intn("a", 10)` give the same number.
 */
data class Recorded(
    val time: Instant,
    val localZone: ZoneId,
    val runtime: Value,
    val zoneData: String,
    val calls: List<RecordedCall>,
    val lastSolution: Int?,
) {
    /**
     * The impure calls of a replay: the [calls] again, in their order. A call after the last recorded call is a live
     * call. This occurs only after a call that stopped the evaluation with an error that is not a builtin error, for
     * example a bug in the builtin, because [record] records only the results and the builtin errors.
     */
    fun impureCalls(): ImpureCalls {
        val recorded = calls.iterator()
        return ImpureCalls { builtin, _, call ->
            if (!recorded.hasNext()) return@ImpureCalls call()
            val next = recorded.next()
            require(next.builtin == builtin.name) { "the replay calls ${builtin.name}, but the record has a call of ${next.builtin}" }
            next.replay()
        }
    }

    /**
     * The parts of the [input] and the [data] that the [query] reads, from one evaluation with no tracer and with the
     * values of this record (see `Prepared.recorded`). A tracer formats the values that it shows, and that reads them in
     * full, so the reads come from an evaluation without one. A query that stops with an error reads nothing here.
     */
    fun reads(query: Rego.Policy.Prepared, input: Value?, data: Value): List<Read> = try {
        query.recorded(input?.let(::ValueSource), data) { lazyInput, lazyData ->
            query.result(lazyInput, lazyData, timestamp = time, localZone = localZone, runtime = runtime, impureCalls = impureCalls())
        }.reads.compact()
    } catch (_: RegoException) {
        emptyList()
    }

    companion object {
        /** Evaluates the [query] with the [input] and the [data] one time, and records its values. */
        fun record(rego: Rego, query: Rego.Policy.Prepared, input: Value?, data: Value): Recorded {
            val calls = ArrayList<RecordedCall>()
            val record = ImpureCalls { builtin, _, call -> call(builtin.name, call).also(calls::add).replay() }
            val time = rego.clock.instant()
            var steps = 0
            var lastSolution: Int? = null
            val tracer = { event: TraceEvent ->
                steps++
                if (event is TraceEvent.Step && event.op == Op.EXIT && event.queryId == 0) lastSolution = steps
            }
            try {
                query.result(input, data, timestamp = time, localZone = rego.localZone, runtime = rego.runtime, tracer = tracer, impureCalls = record)
            } catch (_: RegoException) {
                // The replay gives the error again, at its step.
            }
            return Recorded(time, rego.localZone, rego.runtime, ZoneData.version, calls, lastSolution)
        }

        private fun call(builtin: String, call: () -> List<Value>): RecordedCall = try {
            RecordedCall.Result(builtin, call().firstOrNull())
        } catch (e: BuiltinException) {
            RecordedCall.Error(builtin, e.message ?: "", e.isTypeError)
        }
    }
}
