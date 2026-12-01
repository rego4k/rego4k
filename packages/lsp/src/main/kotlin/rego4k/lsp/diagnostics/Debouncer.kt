package rego4k.lsp.diagnostics

import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.time.Duration

/**
 * Runs a task after the changes stop for the time [delay]. Each [submit] cancels the task that waits, if one waits.
 * Thus the server compiles the workspace one time after a sequence of key presses, not after each key press.
 * The tasks run one at a time, on one thread.
 */
class Debouncer(private val delay: Duration) : AutoCloseable {
    private val executor = Executors.newSingleThreadScheduledExecutor { Thread(it, "rego4k-lsp-debouncer").apply { isDaemon = true } }
    private var waiting: ScheduledFuture<*>? = null

    @Synchronized
    fun submit(task: () -> Unit) {
        waiting?.cancel(false)
        waiting = executor.schedule(task, delay.inWholeMilliseconds, TimeUnit.MILLISECONDS)
    }

    override fun close() {
        executor.shutdownNow()
    }
}
