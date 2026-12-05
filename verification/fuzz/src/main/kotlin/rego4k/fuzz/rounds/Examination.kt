package rego4k.fuzz.rounds

import rego4k.fuzz.targets.Case
import rego4k.fuzz.targets.Examiner
import rego4k.fuzz.targets.Fault
import rego4k.fuzz.targets.Target
import rego4k.fuzz.targets.Verdict
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.time.Duration

/**
 * Examines cases of the [target], one at a time. An examiner that throws, or that takes more than the [limit], gives a
 * [Fault]. A thread of the JVM cannot stop another thread. Thus after a time-out, the old thread stays, and the next
 * case gets a new thread and a new examiner. The stack of the thread is large, because a generated case can nest deeply.
 */
class Examination<C : Case>(private val target: Target<C>, private val limit: Duration) : AutoCloseable {
    private var examiner: Examiner<C>? = null
    private var thread: Thread? = null
    private var executor = executor()

    private fun executor(): ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(null, r, "examine ${target.name}", STACK_SIZE).apply { isDaemon = true }.also { thread = it }
    }

    fun examine(case: C): Verdict {
        val examiner = examiner ?: target.examiner().also { examiner = it }
        val verdict = executor.submit<Verdict> { examiner.examine(case) }
        return try {
            verdict.get(limit.inWholeMilliseconds, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            val stack = thread?.stackTrace.orEmpty().take(TRACE_LINES).joinToString("") { "\n\tat $it" }
            close()
            executor = executor()
            Fault(Fault.TIMEOUT, case, "no verdict after $limit$stack")
        } catch (e: ExecutionException) {
            Fault(Fault.CRASH, case, e.cause!!.stackTraceToString().lines().take(TRACE_LINES).joinToString("\n"))
        }
    }

    override fun close() {
        executor.shutdownNow()
        examiner?.close()
        examiner = null
    }

    private companion object {
        const val STACK_SIZE = 512L * 1024 * 1024
        const val TRACE_LINES = 12
    }
}

/**
 * Calls [work] for each of the [tasks], on [workers] threads. Each thread has its own [Examination] of the [target]. If a
 * thread stops with an exception, the function throws after all the threads stop, because the round is not complete.
 */
fun <C : Case, T : Any> inParallel(target: Target<C>, workers: Int, limit: Duration, tasks: Sequence<T>, work: (T, Examination<C>) -> Unit) {
    val left = tasks.iterator()
    fun next(): T? = synchronized(left) { if (left.hasNext()) left.next() else null }
    val failures = ConcurrentLinkedQueue<Throwable>()
    val threads = List(workers) {
        Thread {
            try {
                Examination(target, limit).use { examination -> while (true) work(next() ?: break, examination) }
            } catch (e: Throwable) {
                failures += e
            }
        }.apply { start() }
    }
    threads.forEach { it.join() }
    failures.firstOrNull()?.let { throw IllegalStateException("a thread stopped, so the round of ${target.name} is not complete", it) }
}
