package rego4k.lsp.diagnostics

import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.time.Duration
import kotlin.time.toKotlinDuration

/**
 * Runs a task after the changes stop for the time [delay]. Each [submit] cancels the task that waits, if one waits.
 * Thus the server compiles the workspace one time after a sequence of key presses, not after each key press.
 * The tasks run one at a time, on one thread.
 */
class Debouncer(private val delay: Duration) : AutoCloseable {
    /** Creates a debouncer with a [java.time.Duration] [delay], for Java callers. */
    constructor(delay: java.time.Duration) : this(delay.toKotlinDuration())
    private val executor = Executors.newSingleThreadScheduledExecutor { Thread(it, "rego4k-lsp-debouncer").apply { isDaemon = true } }
    private var waiting: ScheduledFuture<*>? = null

    @Synchronized
    fun submit(task: () -> Unit) {
        waiting?.cancel(false)
        waiting = executor.schedule(task, delay.inWholeMilliseconds, TimeUnit.MILLISECONDS)
    }

    /**
     * Cancels the task that waits, and stops the thread after the task that runs. It does not interrupt the task that runs.
     * An interrupt closes an interruptible channel, for example a pipe to the client, while the task writes to it.
     */
    @Synchronized
    override fun close() {
        waiting?.cancel(false)
        executor.shutdown()
    }
}
