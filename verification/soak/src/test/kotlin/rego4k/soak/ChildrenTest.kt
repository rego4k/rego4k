package rego4k.soak

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Instant

class ChildrenTest {
    @TempDir
    lateinit var dir: File

    private val log get() = File(dir, "logs/child.log")
    private val later = Instant.now().plusSeconds(60)

    @Test
    fun `a child that ends gives its exit code, and its output goes to the log`() {
        assertEquals(Ending.Exited(3), Children().run(listOf("sh", "-c", "echo hello; exit 3"), dir, log, later) { false })
        assertEquals("hello\n", log.readText())
    }

    @Test
    fun `the stop file stops a child and its descendants`() {
        val started = System.nanoTime()
        val pid = File(dir, "pid")
        val stop = File(dir, "STOP")
        val command = listOf("sh", "-c", "sleep 60 & echo \$! > ${pid.path}; touch ${stop.path}; wait")
        assertEquals(Ending.Stopped, Children().run(command, dir, log, later) { stop.exists() })
        assertTrue(System.nanoTime() - started < 30_000_000_000L)
        val sleep = ProcessHandle.of(pid.readText().trim().toLong())
        assertTrue(sleep.isEmpty || !sleep.get().isAlive, "the descendant stopped")
    }

    @Test
    fun `a child that a signal stops while the run stops is stopped, else it has the exit code of the signal`() {
        val stop = File(dir, "STOP")
        val command = listOf("sh", "-c", "touch ${stop.path}; kill -INT \$\$")
        assertEquals(Ending.Stopped, Children().run(command, dir, log, later) { stop.exists() })
        assertEquals(Ending.Exited(130), Children().run(listOf("sh", "-c", "kill -INT \$\$"), dir, log, later) { false })
    }

    @Test
    fun `the deadline stops a child, and a closed set of children starts no more`() {
        val children = Children()
        assertEquals(Ending.Stopped, children.run(listOf("sleep", "60"), dir, log, Instant.now()) { false })
        children.close()
        assertEquals(Ending.Stopped, children.run(listOf("true"), dir, log, later) { false })
    }

    @Test
    fun `a child stops when the machine has too little free memory`() {
        var free = 8L
        val children = Children(minimumMemory = 4, availableMemory = { free.also { free -= 2 } })
        assertEquals(Ending.LowMemory, children.run(listOf("sleep", "60"), dir, log, later) { false })
    }
}
