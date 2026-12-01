package rego4k.lsp.diagnostics

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.time.Duration

class DebouncerTest {
    /**
     * The server closes the [Debouncer] at `shutdown`. If the task that runs writes to an interruptible channel, for
     * example a pipe to the client, an interrupt closes the channel. Then the server cannot send its answer to `shutdown`.
     */
    @Test
    fun `close does not interrupt the task that runs`() {
        val started = CountDownLatch(1)
        val ended = CountDownLatch(1)
        var interrupted = false
        val debouncer = Debouncer(Duration.ZERO)
        debouncer.submit {
            started.countDown()
            try {
                Thread.sleep(200)
            } catch (_: InterruptedException) {
                interrupted = true
            }
            ended.countDown()
        }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        debouncer.close()
        assertTrue(ended.await(5, TimeUnit.SECONDS))
        assertFalse(interrupted)
    }
}
