package rego4k.debugger.replays

import rego4k.Rego
import rego4k.debugger.recordings.Recording
import rego4k.debugger.recordings.Snapshot
import rego4k.debugger.recordings.Status
import rego4k.errors.RegoException
import rego4k.evaluator.tracers.Op
import rego4k.evaluator.tracers.TraceEvent
import rego4k.evaluator.tracers.TraceNode
import rego4k.values.Value

/**
 * The replay of a [query] with the [input], the [data] and the [recorded] values. Each replay evaluates the query
 * again from the start, with a tracer that counts the steps. It stops the evaluation at the step where it pauses. The
 * [recorded] values make each replay give the same steps. Thus a debugger needs no state between two requests.
 *
 * ```
 * val replay = Replay(query, input, data, Recorded.record(rego, query, input, data), setOf(Breakpoint("policy.rego", 7)))
 * replay.pause(current = 0, Command.START)       // the snapshot at the first step in policy.rego, for example step 4
 * replay.pause(current = 4, Command.CONTINUE)    // at the first expression on line 7 of policy.rego
 * ```
 */
class Replay(
    private val query: Rego.Policy.Prepared,
    private val input: Value?,
    private val data: Value,
    private val recorded: Recorded,
    private val breakpoints: Set<Breakpoint>,
) {
    /**
     * Evaluates the query until the step where [command] pauses after the [current] step, and gives the snapshot
     * there. If the evaluation ends before that step, it gives the snapshot at the end.
     *
     * [Command.START] pauses at the first step in a policy file, so that the user sees the policy at once. If the
     * evaluation ends before such a step, it pauses at step 1.
     *
     * [Command.STEP_OVER], [Command.STEP_OUT] and [Command.CONTINUE] also pause at a breakpoint, and after [STEP_LIMIT]
     * steps, so that one request cannot run for a very long time.
     *
     * A replay walks at most [MAX_STEPS] steps. After them, it stops with an error, because the [Recording] of each
     * step uses memory. The budget of the `Rego` (see `rego4k.budgets.Budget`) also limits each replay.
     *
     * A replay never pauses after the last solution of the query (see [Recorded.lastSolution]): the evaluation then
     * only searches for more solutions. The replay runs to the end, so the snapshot has the results. Its trace has all
     * the steps.
     */
    fun pause(current: Int, command: Command): Snapshot {
        val snapshot = replay(current, command)
        return if (command == Command.START && snapshot.status != Status.PAUSED) replay(1, Command.SHOW) else snapshot
    }

    /**
     * The step of the last failure or error in a policy file, or null if the query finishes with a solution and no
     * error. Used to open a failed test paused where it failed, so the user sees its locals and call stack at once.
     */
    fun failureStep(): Int? {
        var step = 0
        var lastFailInFile: Int? = null
        var lastErrorInFile: Int? = null
        var lastStepInFile: Int? = null
        val tracer = { event: TraceEvent ->
            step++
            if (step > MAX_STEPS) throw TooManySteps()
            val inFile = !event.location?.file.isNullOrEmpty()
            if (inFile) {
                lastStepInFile = step
                when {
                    event is TraceEvent.Error -> lastErrorInFile = step
                    event is TraceEvent.Step && event.op == Op.FAIL -> lastFailInFile = step
                }
            }
        }
        return try {
            query.result(
                input, data, timestamp = recorded.time, localZone = recorded.localZone, runtime = recorded.runtime,
                tracer = tracer, impureCalls = recorded.impureCalls(),
            )
            when {
                lastErrorInFile != null -> lastErrorInFile
                recorded.lastSolution == null -> lastFailInFile
                else -> null
            }
        } catch (_: RegoException) {
            lastErrorInFile ?: lastStepInFile
        } catch (_: TooManySteps) {
            lastErrorInFile ?: lastFailInFile ?: lastStepInFile
        }
    }

    /** Evaluates the query until [pausesAt] is true for a step, or to the end, and gives the snapshot there. */
    private fun replay(current: Int, command: Command): Snapshot {
        val recording = Recording(input, data)
        var step = 0
        var from: TraceEvent? = null
        val tracer = { event: TraceEvent ->
            step++
            if (step > MAX_STEPS) throw TooManySteps()
            recording.record(event)
            if (step == current) from = event
            if (step <= (recorded.lastSolution ?: Int.MAX_VALUE) && pausesAt(event, step, current, from, command)) throw Paused(event)
        }
        return try {
            val result = query.result(
                input, data, timestamp = recorded.time, localZone = recorded.localZone, runtime = recorded.runtime,
                tracer = tracer, impureCalls = recorded.impureCalls(), printHook = recording.printHook,
            )
            recording.snapshot(Status.DONE, null, result.solutions, null)
        } catch (paused: Paused) {
            recording.snapshot(Status.PAUSED, paused.event, emptyList(), null)
        } catch (e: RegoException) {
            recording.snapshot(Status.FAILED, null, emptyList(), e.fullMessage)
        } catch (_: TooManySteps) {
            recording.snapshot(Status.FAILED, null, emptyList(), "the debugger walks at most $MAX_STEPS steps of an evaluation")
        }
    }

    /**
     * True if the replay pauses at the [event] of the [step], after the [current] step with the event [from]. A step over
     * pauses at the next step of a query or an expression in the query of [from], or in a query that holds it. A step
     * out pauses at the next step in a query that holds the query of [from], or at the [Op.EXIT] of that query.
     */
    private fun pausesAt(event: TraceEvent, step: Int, current: Int, from: TraceEvent?, command: Command): Boolean {
        val after = step > current
        val limit = step >= current + STEP_LIMIT
        val depth = from?.depth ?: 0
        return when (command) {
            Command.START -> !event.location?.file.isNullOrEmpty()
            Command.STEP_INTO -> step == current + 1
            Command.STEP_BACK -> step == maxOf(minOf(current - 1, recorded.lastSolution ?: Int.MAX_VALUE), 1)
            Command.SHOW -> step == current
            Command.STEP_OVER -> after && ((event is TraceEvent.Step && event.depth <= depth) || atBreakpoint(event) || limit)
            Command.STEP_OUT -> after && (outOf(from, event) || atBreakpoint(event) || limit)
            Command.CONTINUE -> after && (atBreakpoint(event) || limit)
        }
    }

    /** True if [event] is a step outside the query of [from], or the [Op.EXIT] of that query. */
    private fun outOf(from: TraceEvent?, event: TraceEvent): Boolean =
        event is TraceEvent.Step && (event.depth < (from?.depth ?: 0) || (event.op == Op.EXIT && event.queryId == from?.queryId))

    /** True if a rule or an expression starts at [event] on the line of a breakpoint. */
    private fun atBreakpoint(event: TraceEvent): Boolean {
        val location = event.location ?: return false
        val starts = event is TraceEvent.Step && (event.op == Op.EVAL || (event.op == Op.ENTER && event.node is TraceNode.Rule))
        return starts && Breakpoint(location.file, location.row) in breakpoints
    }

    companion object {
        /** The maximum number of steps of one command. */
        const val STEP_LIMIT = 100_000

        /** The maximum number of steps of one replay. */
        const val MAX_STEPS = 1_000_000
    }
}

/** Stops the evaluation at the step where a [Replay] pauses. It is not a [RegoException], so no part of the evaluator catches it. */
private class Paused(val event: TraceEvent) : RuntimeException("paused by the debugger", null, false, false)

/** Stops a [Replay] after [Replay.MAX_STEPS] steps. As [Paused], it is not a [RegoException]. */
private class TooManySteps : RuntimeException("too many steps for the debugger", null, false, false)
