package rego4k.soak.rounds

import rego4k.fuzz.FuzzCase
import rego4k.fuzz.engines.Engine
import rego4k.fuzz.engines.OpaEval
import rego4k.fuzz.engines.OpaServer
import rego4k.fuzz.engines.Rego4kEngine
import rego4k.fuzz.engines.servable
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

/**
 * A form of native OPA that the soak run compares with rego4k. The fuzzer of `verification/fuzz` uses the server and
 * uses `opa eval` only for the cases that the server cannot run. The soak run compares rego4k with each form apart.
 */
enum class Oracle(val label: String) {
    /** `opa eval`, one process for each case. It can run each case. */
    EVAL("opa eval"),

    /** `opa run --server`. It runs only the cases that it can give correctly (see [servable]). */
    SERVER("opa run --server");

    fun runs(case: FuzzCase) = this == EVAL || servable(case)
}

/** The engines of one worker thread: rego4k, and each [Oracle]. */
class Engines(opa: File) : AutoCloseable {
    val rego4k = Rego4kEngine()
    private val eval = OpaEval(opa)
    private val server = OpaServer(opa)

    fun of(oracle: Oracle): Engine = when (oracle) {
        Oracle.EVAL -> eval
        Oracle.SERVER -> server
    }

    override fun close() {
        eval.close()
        server.close()
    }
}

/**
 * Calls [work] for each of the [tasks], on [workers] threads. Each thread has its own [Engines]. The threads have a
 * large stack, because a generated case can nest deeply. If a thread stops with an exception, the function throws
 * after all threads stop.
 */
fun <T> inParallel(opa: File, workers: Int, tasks: List<T>, work: (T, Engines) -> Unit) {
    val next = AtomicInteger()
    val failures = ConcurrentLinkedQueue<Throwable>()
    val threads = (0 until workers).map { w ->
        Thread(null, {
            try {
                Engines(opa).use { engines -> while (true) work(tasks.getOrNull(next.getAndIncrement()) ?: break, engines) }
            } catch (e: Throwable) {
                failures += e
            }
        }, "round-$w", 512L * 1024 * 1024).apply { start() }
    }
    threads.forEach { it.join() }
    failures.firstOrNull()?.let { throw IllegalStateException("a worker stopped, so the round is not complete", it) }
}
