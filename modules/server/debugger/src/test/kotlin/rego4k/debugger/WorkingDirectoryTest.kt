package rego4k.debugger

import org.http4k.client.JavaHttpClient
import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.http4k.core.Status.Companion.OK
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.ServerSocket
import java.net.Socket

/**
 * The debugger reads the Datastar client and the stylesheet from the classpath. Thus it works in any working directory,
 * for example in an application that has the debugger in a jar. The test runs `main` in an empty directory.
 */
class WorkingDirectoryTest {
    @Test
    fun `the debugger serves its page and the Datastar client in an other working directory`(@TempDir dir: File) {
        val port = ServerSocket(0).use { it.localPort }
        val java = File(System.getProperty("java.home"), "bin/java").path
        val process = ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), "rego4k.debugger.MainKt", port.toString())
            .directory(dir).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        try {
            while (runCatching { Socket("127.0.0.1", port).close() }.isFailure) {
                check(process.isAlive) { "the debugger stopped" }
                Thread.sleep(50)
            }
            val client = JavaHttpClient()
            val page = client(Request(GET, "http://127.0.0.1:$port/"))
            assertEquals(OK, page.status)
            for (stylesheet in listOf("sources.css", "debugger.css")) {
                assertTrue(page.bodyString().contains(File("src/main/kotlin/rego4k/debugger/components/$stylesheet").readText())) { "the page has no $stylesheet" }
            }
            val datastar = client(Request(GET, "http://127.0.0.1:$port/datastar.js"))
            assertTrue(datastar.bodyString().startsWith("// Datastar v1.0.5"))
        } finally {
            process.destroy()
        }
    }
}
