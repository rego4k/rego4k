package rego4k.debugger.sessions

import rego4k.Rego
import rego4k.debugger.recordings.Recording
import rego4k.debugger.recordings.Snapshot
import rego4k.debugger.recordings.Status
import rego4k.errors.RegoException
import rego4k.evaluator.tracers.Op
import rego4k.evaluator.tracers.TraceEvent
import rego4k.values.Value
import java.util.concurrent.LinkedBlockingQueue

/**
 * One evaluation of a [query] in a debugger. The evaluation runs on a thread of its own. At each step, the tracer of the
 * evaluation decides if the evaluation pauses (see [Command]). To pause, the thread gives a [Snapshot] to the caller
 * and waits for the next [Command]. Thus the evaluation really stops at the step: the evaluator waits in the call of
 * the tracer, with all its state.
 *
 * ```
 * val session = Session(policy.prepare("data.app.allow"), input, Obj.EMPTY, setOf(Breakpoint("policy.rego", 7)))
 * session.start()                    // pauses at the first step: Enter query
 * session.send(Command.CONTINUE)     // pauses at the first expression on line 7 of policy.rego
 * session.send(Command.STEP_OVER)    // pauses at the end of that expression
 * ```
 *
 * The methods [start] and [send] wait until the evaluation pauses or ends. One caller at a time can use them.
 */
class Session(
    private val query: Rego.Policy.Prepared,
    private val input: Value?,
    private val data: Value,
    breakpoints: Set<Breakpoint>,
) {
    /** The breakpoints. A change applies at the next step. */
    @Volatile
    var breakpoints: Set<Breakpoint> = breakpoints

    private val commands = LinkedBlockingQueue<Command>()
    private val snapshots = LinkedBlockingQueue<Snapshot>()

    /** The last snapshot that [start] or [send] gave, or null before [start]. */
    private var last: Snapshot? = null

    // The state of the thread of the evaluation.
    private val recording = Recording(input, data)
    private var command = Command.STEP_INTO

    /** The depth of the step where the last [command] came. */
    private var from = 0

    /** Starts the evaluation, and returns the snapshot at its first step. */
    @Synchronized
    fun start(): Snapshot {
        check(last == null) { "the session has started" }
        Thread(::evaluate, "rego4k-debugger").apply { isDaemon = true }.start()
        return snapshots.take().also { last = it }
    }

    /** Continues the paused evaluation with [command], and returns the snapshot at the next pause or at the end. */
    @Synchronized
    fun send(command: Command): Snapshot {
        val last = checkNotNull(last) { "the session has not started" }
        if (last.status != Status.PAUSED) return last
        commands.put(command)
        return snapshots.take().also { this.last = it }
    }

    /** True after [stop]. The evaluation stops at its next step. */
    @Volatile
    private var stopped = false

    /**
     * Stops the evaluation, and does not wait. A paused evaluation stops at once, and a running evaluation stops at its
     * next step. Then [send] gives the last snapshot, with the status [Status.STOPPED].
     */
    fun stop() {
        stopped = true
        commands.put(Command.STOP)
    }

    /** The evaluation, on its own thread. At the end, it gives the last snapshot. */
    private fun evaluate() {
        val end = try {
            recording.snapshot(Status.DONE, null, query.eval(input, data, tracer = ::trace), null)
        } catch (_: Stopped) {
            recording.snapshot(Status.STOPPED, null, emptyList(), null)
        } catch (e: RegoException) {
            recording.snapshot(Status.FAILED, null, emptyList(), e.fullMessage)
        } catch (e: RuntimeException) {
            recording.snapshot(Status.FAILED, null, emptyList(), e.toString())
        }
        snapshots.put(end)
    }

    /** The tracer of the evaluation: it records the [event], and pauses if it must. */
    private fun trace(event: TraceEvent) {
        if (stopped) throw Stopped()
        recording.record(event)
        if (!pausesAt(event)) return
        snapshots.put(recording.snapshot(Status.PAUSED, event, emptyList(), null))
        val next = commands.take()
        if (next == Command.STOP) throw Stopped()
        command = next
        from = event.depth
    }

    private fun pausesAt(event: TraceEvent): Boolean = atBreakpoint(event) || when (command) {
        Command.STEP_INTO -> true
        Command.STEP_OVER -> event.depth <= from
        Command.STEP_OUT -> event.depth < from
        Command.CONTINUE, Command.STOP -> false
    }

    /** True if a node starts at [event] on the line of a breakpoint. */
    private fun atBreakpoint(event: TraceEvent): Boolean {
        val location = event.location ?: return false
        return event is TraceEvent.Port && event.op == Op.ENTER && breakpoints.any { it.file == location.file && it.row == location.row }
    }
}

/** Stops the evaluation of a [Session] at a [Command.STOP]. It is not a [RegoException], so no part of the evaluator catches it. */
private class Stopped : RuntimeException("stopped by the debugger")
