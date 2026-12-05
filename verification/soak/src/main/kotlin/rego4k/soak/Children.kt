package rego4k.soak

import rego4k.fuzz.records.Machine
import java.io.File
import java.time.Instant
import java.util.concurrent.TimeUnit

/** How a child process ended. */
sealed interface Ending {
    /** The process stopped by itself with the exit [code]. */
    data class Exited(val code: Int) : Ending

    /** The run stopped the process, because of the stop file, Ctrl-C or the end of the time. */
    data object Stopped : Ending

    /** The run stopped the process, because the machine had too little free memory. */
    data object LowMemory : Ending
}

/**
 * The child processes of the run: a JVM for each round of fuzzing and each batch of PIT. A new JVM for each unit
 * limits the memory, and the end of the JVM stops its OPA servers and the threads that hit their time-out. Only one child
 * runs at a time. If the machine has less than [minimumMemory] bytes of free memory, the run stops the child. Else the
 * operating system can stop any process, or the machine.
 */
class Children(private val minimumMemory: Long = Machine.GB, private val availableMemory: () -> Long = Machine::availableMemory) {
    @Volatile private var current: Process? = null
    @Volatile private var closed = false

    /**
     * Runs the [command] in the [directory], with its output in the [log], until it ends. If the time passes the
     * [deadline], or if [stop] gives true, the function stops the process and its descendants. If a signal stopped the
     * process and the run stops, the ending is [Ending.Stopped], not an exit code.
     */
    fun run(command: List<String>, directory: File, log: File, deadline: Instant, stop: () -> Boolean): Ending {
        log.parentFile.mkdirs()
        val process = synchronized(this) {
            if (closed) return Ending.Stopped
            ProcessBuilder(command).directory(directory).redirectErrorStream(true).redirectOutput(log).start().also { current = it }
        }
        try {
            while (!process.waitFor(2, TimeUnit.SECONDS)) {
                if (closed || stop() || Instant.now() > deadline) {
                    kill(process)
                    return Ending.Stopped
                }
                if (availableMemory() < minimumMemory) {
                    kill(process)
                    return Ending.LowMemory
                }
            }
            val code = process.exitValue()
            // Ctrl-C in a terminal sends SIGINT to the child too, and the child can end before the hook of the run
            // starts. An exit code of 128 or more tells that a signal stopped the child.
            if (code >= 128) repeat(SIGNAL_WAIT_SECONDS) { if (closed || stop()) return Ending.Stopped else Thread.sleep(1000) }
            return if (closed || stop()) Ending.Stopped else Ending.Exited(code)
        } finally {
            current = null
        }
    }

    /** Stops the child that runs, and starts no more children. The hook of Ctrl-C calls it. */
    fun close() {
        synchronized(this) { closed = true }
        current?.let(::kill)
    }

    /** Stops the [process] and its descendants, for example the minions of PIT and the OPA servers of a round. */
    private fun kill(process: Process) {
        val all = process.descendants().toList() + process.toHandle()
        all.forEach { it.destroy() }
        if (!process.waitFor(10, TimeUnit.SECONDS)) all.forEach { it.destroyForcibly() }
    }

    private companion object {
        /** The seconds that [run] waits for a stop of the run after a signal stopped the child. */
        const val SIGNAL_WAIT_SECONDS = 5
    }
}
